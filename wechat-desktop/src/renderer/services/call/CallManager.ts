import type { CallAction, CallSignalPayload, CallType, CurrentUser } from '@shared/types';
import { wsClient } from '@/services/websocket/WSClient';
import { useCallStore } from '@/store/call';
import { ElMessage } from 'element-plus';
import { v4 as uuidv4 } from 'uuid';

/** 网络中断恢复窗口（毫秒）——spec 5.8.8：30 秒内恢复则继续通话 */
const RECONNECT_TIMEOUT_MS = 30_000;

/** 媒体流变化回调 */
type StreamListener = (local: MediaStream | null, remote: MediaStream | null) => void;

/**
 * 通话管理器：WebRTC RTCPeerConnection 生命周期 + 信令交换
 *
 * 职责：
 * - 发起/应答/拒绝/挂断，并发送对应信令
 * - 获取本地媒体（麦克风/摄像头），建立 PeerConnection，交换 SDP/ICE
 * - 静音/摄像头开关作用于真实媒体轨，并同步信令
 * - 媒体真正建立（connectionState === connected）后才开始计时
 * - 监听 ICE 断线，进入「重连中」状态，30 秒未恢复则结束通话
 */
class CallManager {
  private pc: RTCPeerConnection | null = null;
  private localStream: MediaStream | null = null;
  private remoteStream: MediaStream | null = null;
  private currentCallId = '';
  /** PeerConnection 是否已连接（避免重复触发计时） */
  private connected = false;
  /** PeerConnection 尚未建立时缓存的 ICE 候选 */
  private pendingIce: RTCIceCandidateInit[] = [];
  /** 网络恢复观察定时器 */
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private listeners = new Set<StreamListener>();

  /** 本地媒体流（供视图绑定 <video>） */
  get localMediaStream(): MediaStream | null {
    return this.localStream;
  }

  /** 远端媒体流（供视图绑定 <video>） */
  get remoteMediaStream(): MediaStream | null {
    return this.remoteStream;
  }

  /** 订阅媒体流变化，返回取消订阅函数 */
  onStreams(listener: StreamListener): () => void {
    this.listeners.add(listener);
    listener(this.localStream, this.remoteStream);
    return () => {
      this.listeners.delete(listener);
    };
  }

  private emitStreams(): void {
    this.listeners.forEach((l) => l(this.localStream, this.remoteStream));
  }

  /** 主叫发起 */
  async invite(peer: CurrentUser, callType: CallType): Promise<string> {
    const callStore = useCallStore();
    if (callStore.phase !== 'IDLE') {
      const reason = '当前正在通话中，无法发起新呼叫';
      ElMessage.warning(reason);
      throw new Error(reason);
    }
    if (!wsClient.isConnected) {
      const reason = '网络未连接，无法发起呼叫';
      ElMessage.error(reason);
      throw new Error(reason);
    }
    const callId = uuidv4();
    this.currentCallId = callId;
    callStore.startOutgoing(peer, callType, callId);
    const sent = wsClient.send<CallSignalPayload>('CALL_SIGNAL', {
      action: 'INVITE',
      callId,
      targetUserId: peer.userId,
      callType,
    });
    if (!sent) {
      callStore.hangup();
      const reason = '呼叫信令发送失败，请检查网络连接';
      ElMessage.error(reason);
      throw new Error(reason);
    }
    return callId;
  }

  /** 被叫接听：取本地媒体 → 建 PeerConnection → 发 ACCEPT 信令 */
  async accept(): Promise<void> {
    const callStore = useCallStore();
    if (!callStore.peer) return;
    if (callStore.phase !== 'RINGING') return;

    try {
      await this.initLocalStream(callStore.callType);
    } catch (e: unknown) {
      // 设备权限不足：按 spec 5.8.3 不建立不完整的通话状态
      const reason = (e as Error).message;
      callStore.setEndReason(reason);
      ElMessage.error(reason);
      this.reject();
      return;
    }

    await this.createPeerConnection();
    callStore.accept();
    const sent = this.sendSignal('ACCEPT');
    if (!sent) {
      ElMessage.error('接听信令发送失败');
      this.hangup();
    }
  }

  /** 拒绝（仅被叫，未接通时） */
  reject(): void {
    const callStore = useCallStore();
    if (callStore.phase === 'IDLE') return;
    if (callStore.phase === 'RINGING') {
      this.sendSignal('REJECT');
    } else {
      this.sendSignal('HANGUP');
    }
    this.cleanup();
    callStore.hangup();
  }

  /** 挂断 / 取消（按当前阶段发送 CANCEL / REJECT / HANGUP） */
  hangup(): void {
    const callStore = useCallStore();
    if (callStore.phase === 'IDLE') return;
    const phase = callStore.phase;
    if (phase === 'CALLING') {
      // 主叫在对方接听前取消
      this.sendSignal('CANCEL');
    } else if (phase === 'RINGING') {
      this.sendSignal('REJECT');
    } else {
      this.sendSignal('HANGUP');
    }
    this.cleanup();
    callStore.hangup();
  }

  /** 麦克风静音开关：作用于本地音轨 + 发送 MUTE/UNMUTE 信令 */
  toggleMute(): void {
    const callStore = useCallStore();
    const track = this.localStream?.getAudioTracks()[0];
    if (!track) {
      ElMessage.warning('未获取到麦克风音轨，无法静音');
      return;
    }
    track.enabled = !track.enabled;
    callStore.toggleMute();
    this.sendSignal(callStore.muted ? 'MUTE' : 'UNMUTE');
  }

  /** 摄像头开关：作用于本地视频轨 + 发送 CAMERA_OFF/CAMERA_ON 信令 */
  toggleCamera(): void {
    const callStore = useCallStore();
    const track = this.localStream?.getVideoTracks()[0];
    if (!track) {
      ElMessage.warning('未获取到摄像头画面轨道，无法开关摄像头');
      return;
    }
    track.enabled = !track.enabled;
    callStore.toggleCamera();
    this.sendSignal(callStore.cameraOff ? 'CAMERA_OFF' : 'CAMERA_ON');
  }

  /** 处理服务端转发的信令 */
  async handleSignal(payload: CallSignalPayload): Promise<void> {
    const callStore = useCallStore();
    switch (payload.action) {
      case 'INVITE': {
        if (callStore.phase !== 'IDLE') {
          // 已在通话中：按忙线处理，拒绝本次呼叫（使用本次呼叫的 callId）
          wsClient.send<CallSignalPayload>('CALL_SIGNAL', {
            action: 'REJECT',
            callId: payload.callId,
            targetUserId: payload.callerId,
          });
          return;
        }
        callStore.startIncoming(
          {
            userId: payload.callerId!,
            account: '',
            nickname: payload.callerNickname ?? '',
          },
          payload.callType ?? 'VOICE',
          payload.callId,
        );
        this.currentCallId = payload.callId;
        break;
      }
      case 'ACCEPT': {
        if (callStore.phase !== 'CALLING') break;
        try {
          await this.initLocalStream(callStore.callType);
        } catch (e: unknown) {
          const reason = (e as Error).message;
          callStore.setEndReason(reason);
          ElMessage.error(reason);
          this.hangup();
          return;
        }
        await this.createPeerConnection();
        callStore.accept();
        await this.createAndSendOffer();
        break;
      }
      case 'REJECT':
        this.endWithReason('对方已拒绝通话');
        break;
      case 'CANCEL':
        this.endWithReason('对方已取消呼叫');
        break;
      case 'BUSY':
        this.endWithReason('对方忙，请稍后再试');
        break;
      case 'TIMEOUT':
        this.endWithReason('对方无应答，未接听');
        break;
      case 'NETWORK_END':
        this.endWithReason('通话因网络异常结束');
        break;
      case 'HANGUP':
        this.endWithReason('对方已挂断');
        break;
      case 'ERROR':
        this.endWithReason(payload.error || '呼叫失败');
        break;
      case 'OFFLINE':
        this.endWithReason('对方当前不在线');
        break;
      case 'SDP_OFFER':
        try {
          await this.pc?.setRemoteDescription(
            new RTCSessionDescription(payload.data as RTCSessionDescriptionInit),
          );
          // 远端描述就绪后再补投此前缓存的 ICE 候选
          await this.flushPendingIce();
          await this.createAndSendAnswer();
        } catch (e: unknown) {
          ElMessage.error('协商通话参数失败');
          console.warn('SDP_OFFER 处理失败', e);
          this.hangup();
        }
        break;
      case 'SDP_ANSWER':
        try {
          await this.pc?.setRemoteDescription(
            new RTCSessionDescription(payload.data as RTCSessionDescriptionInit),
          );
          await this.flushPendingIce();
        } catch (e: unknown) {
          ElMessage.error('协商通话参数失败');
          console.warn('SDP_ANSWER 处理失败', e);
          this.hangup();
        }
        break;
      case 'ICE_CANDIDATE':
        await this.addIceCandidate(payload.data as RTCIceCandidateInit | undefined);
        break;
      case 'MUTE':
        callStore.setRemoteMuted(true);
        break;
      case 'UNMUTE':
        callStore.setRemoteMuted(false);
        break;
      case 'CAMERA_ON':
        callStore.setRemoteCameraOff(false);
        break;
      case 'CAMERA_OFF':
        callStore.setRemoteCameraOff(true);
        break;
    }
  }

  /** 结束通话并提示原因 */
  private endWithReason(reason: string): void {
    const callStore = useCallStore();
    if (callStore.phase === 'IDLE') return;
    callStore.setEndReason(reason);
    this.cleanup();
    callStore.hangup();
    ElMessage.info(reason);
  }

  /** 发送信令 */
  private sendSignal(action: CallAction, data?: unknown): boolean {
    const callStore = useCallStore();
    if (!callStore.callId || !callStore.peer) return false;
    return wsClient.send<CallSignalPayload>('CALL_SIGNAL', {
      action,
      callId: callStore.callId,
      targetUserId: callStore.peer.userId,
      data,
    });
  }

  /** 获取本地媒体流（失败时抛出可读错误） */
  private async initLocalStream(callType: CallType): Promise<void> {
    const constraints: MediaStreamConstraints = {
      audio: true,
      video: callType === 'VIDEO',
    };
    let stream: MediaStream;
    try {
      stream = await navigator.mediaDevices.getUserMedia(constraints);
    } catch (e: unknown) {
      throw new Error(describeMediaError(e, callType));
    }
    this.localStream = stream;
    this.emitStreams();
  }

  /** 创建 RTCPeerConnection 并挂接轨道、ICE、连接状态监听 */
  private async createPeerConnection(): Promise<void> {
    this.closePeerConnection();
    const pc = new RTCPeerConnection({
      iceServers: [
        { urls: 'stun:stun.l.google.com:19302' },
        // TURN 服务器由配置注入
      ],
    });
    this.pc = pc;
    this.connected = false;

    // 添加本地轨道
    this.localStream?.getTracks().forEach((track) => {
      pc.addTrack(track, this.localStream!);
    });
    // ICE 候选
    pc.onicecandidate = (e) => {
      if (e.candidate) {
        this.sendSignal('ICE_CANDIDATE', e.candidate.toJSON());
      }
    };
    // 远端流
    pc.ontrack = (e) => {
      this.remoteStream = e.streams[0] ?? new MediaStream([e.track]);
      this.emitStreams();
    };
    // 媒体真正建立后才开始计时
    pc.onconnectionstatechange = () => {
      if (this.pc !== pc) return;
      if (pc.connectionState === 'connected') {
        this.handleConnected();
      } else if (pc.connectionState === 'failed') {
        this.handleNetworkFailure();
      }
    };
    // 网络中断 / 恢复
    pc.oniceconnectionstatechange = () => {
      if (this.pc !== pc) return;
      const state = pc.iceConnectionState;
      if (state === 'disconnected') {
        this.startReconnectWatch();
      } else if (state === 'connected' || state === 'completed') {
        this.clearReconnectWatch();
      } else if (state === 'failed') {
        this.handleNetworkFailure();
      }
    };
  }

  /** PeerConnection connected：标记通话成立并开始计时 */
  private handleConnected(): void {
    if (this.connected) return;
    this.connected = true;
    this.clearReconnectWatch();
    useCallStore().markConnected();
  }

  /** 进入「网络异常，正在尝试恢复」状态并计时 */
  private startReconnectWatch(): void {
    const callStore = useCallStore();
    if (this.reconnectTimer) return;
    callStore.setReconnecting(true);
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      this.handleNetworkFailure();
    }, RECONNECT_TIMEOUT_MS);
  }

  /** 恢复连接 */
  private clearReconnectWatch(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    const callStore = useCallStore();
    if (callStore.phase === 'RECONNECTING') {
      callStore.setReconnecting(false);
    }
  }

  /** 网络异常结束通话（spec 5.8.8） */
  private handleNetworkFailure(): void {
    const callStore = useCallStore();
    if (callStore.phase === 'IDLE') return;
    this.clearReconnectWatch();
    const reason = '通话因网络异常结束';
    callStore.setEndReason(reason);
    // 通知对端：NETWORK_END 为协议约定的异常结束动作，
    // 服务端当前未实现该 action（仅记录日志），同时补发 HANGUP 保证服务端释放通话。
    this.sendSignal('NETWORK_END');
    this.sendSignal('HANGUP');
    this.cleanup();
    callStore.hangup();
    ElMessage.error(reason);
  }

  /**
   * 添加 ICE 候选
   * addIceCandidate 要求已存在远端描述，否则会抛 InvalidStateError，
   * 因此在 PeerConnection 未创建或远端描述未就绪时先缓存。
   */
  private async addIceCandidate(candidate?: RTCIceCandidateInit): Promise<void> {
    if (!candidate) return;
    if (!this.pc || !this.pc.remoteDescription) {
      this.pendingIce.push(candidate);
      return;
    }
    try {
      await this.pc.addIceCandidate(new RTCIceCandidate(candidate));
    } catch (e: unknown) {
      console.warn('添加 ICE 候选失败', e);
    }
  }

  /** 冲刷缓存的 ICE 候选（远端描述就绪后调用） */
  private async flushPendingIce(): Promise<void> {
    if (!this.pc || !this.pc.remoteDescription || this.pendingIce.length === 0) return;
    const candidates = this.pendingIce;
    this.pendingIce = [];
    for (const c of candidates) {
      try {
        await this.pc.addIceCandidate(new RTCIceCandidate(c));
      } catch (e: unknown) {
        console.warn('冲刷 ICE 候选失败', e);
      }
    }
  }

  private async createAndSendOffer(): Promise<void> {
    if (!this.pc) return;
    const offer = await this.pc.createOffer();
    await this.pc.setLocalDescription(offer);
    this.sendSignal('SDP_OFFER', offer);
  }

  private async createAndSendAnswer(): Promise<void> {
    if (!this.pc) return;
    const answer = await this.pc.createAnswer();
    await this.pc.setLocalDescription(answer);
    this.sendSignal('SDP_ANSWER', answer);
  }

  /** 关闭 PeerConnection（保留本地流，由 cleanup 统一释放） */
  private closePeerConnection(): void {
    const pc = this.pc;
    this.pc = null;
    if (pc) {
      pc.onicecandidate = null;
      pc.ontrack = null;
      pc.onconnectionstatechange = null;
      pc.oniceconnectionstatechange = null;
      pc.close();
    }
  }

  /** 释放全部媒体资源与监听 */
  private cleanup(): void {
    this.clearReconnectWatch();
    this.localStream?.getTracks().forEach((t) => t.stop());
    this.localStream = null;
    this.remoteStream = null;
    this.closePeerConnection();
    this.pendingIce = [];
    this.connected = false;
    this.currentCallId = '';
    this.emitStreams();
  }
}

/** 设备错误可读文案（spec 5.8.3 设备不可用或权限被拒绝） */
function describeMediaError(e: unknown, callType: CallType): string {
  const name = (e as { name?: string })?.name ?? '';
  const device = callType === 'VIDEO' ? '麦克风和摄像头' : '麦克风';
  switch (name) {
    case 'NotAllowedError':
    case 'SecurityError':
      return `未获得${device}权限，请在系统设置中授权后重试`;
    case 'NotFoundError':
    case 'OverconstrainedError':
      return `未检测到可用的${device}设备`;
    case 'NotReadableError':
      return `${device}被其他应用占用，请关闭占用程序后重试`;
    default:
      return `无法获取${device}：${(e as Error)?.message || '未知错误'}`;
  }
}

export const callManager = new CallManager();
