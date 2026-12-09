import { defineStore } from 'pinia';
import type { CallType, CurrentUser } from '@shared/types';

export type CallPhase =
  | 'IDLE'
  | 'CALLING'
  | 'RINGING'
  | 'CONNECTING'
  | 'IN_CALL'
  | 'RECONNECTING';

interface State {
  phase: CallPhase;
  callId: string;
  callType: CallType;
  peer: CurrentUser | null;
  /** 本地麦克风静音 */
  muted: boolean;
  /** 本地摄像头关闭 */
  cameraOff: boolean;
  /** 对端麦克风静音（由 MUTE/UNMUTE 信令驱动） */
  remoteMuted: boolean;
  /** 对端摄像头关闭（由 CAMERA_OFF/CAMERA_ON 信令驱动） */
  remoteCameraOff: boolean;
  /** 媒体通道是否真正建立（PeerConnection connected） */
  mediaConnected: boolean;
  duration: number;
  /** 结束/异常原因文案 */
  endReason: string;
  _timer: ReturnType<typeof setInterval> | null;
}

/**
 * 通话状态仓库：仅维护状态，不直接发信令、不操作音视频轨。
 * 真实通话动作由 services/call/CallManager 驱动。
 */
export const useCallStore = defineStore('call', {
  state: (): State => ({
    phase: 'IDLE',
    callId: '',
    callType: 'VOICE',
    peer: null,
    muted: false,
    cameraOff: false,
    remoteMuted: false,
    remoteCameraOff: false,
    mediaConnected: false,
    duration: 0,
    endReason: '',
    _timer: null,
  }),
  getters: {
    formattedDuration(): string {
      const m = Math.floor(this.duration / 60)
        .toString()
        .padStart(2, '0');
      const s = (this.duration % 60).toString().padStart(2, '0');
      return `${m}:${s}`;
    },
    /** 通话是否已真正建立（用于判断能否显示通话成功/计时） */
    isEstablished(): boolean {
      return this.mediaConnected && this.phase === 'IN_CALL';
    },
  },
  actions: {
    startOutgoing(peer: CurrentUser, callType: CallType, callId: string) {
      this.peer = peer;
      this.callType = callType;
      this.callId = callId;
      this.phase = 'CALLING';
      this.duration = 0;
      this.endReason = '';
      this.mediaConnected = false;
      this.remoteMuted = false;
      this.remoteCameraOff = false;
    },
    startIncoming(peer: CurrentUser, callType: CallType, callId: string) {
      this.peer = peer;
      this.callType = callType;
      this.callId = callId;
      this.phase = 'RINGING';
      this.duration = 0;
      this.endReason = '';
      this.mediaConnected = false;
      this.remoteMuted = false;
      this.remoteCameraOff = false;
    },
    /**
     * 已应答（信令已发出 / 已收到 ACCEPT），进入媒体连接中。
     * 此处不得开始计时：spec 5.8.2 要求媒体真正建立后才记录通话时长。
     */
    accept() {
      this.phase = 'CONNECTING';
    },
    /** 媒体通道建立（PeerConnection connected），此时才开始计时 */
    markConnected() {
      this.mediaConnected = true;
      this.phase = 'IN_CALL';
      this.startTimer();
    },
    hangup() {
      this.stopTimer();
      this.phase = 'IDLE';
      this.peer = null;
      this.callId = '';
      this.duration = 0;
      this.muted = false;
      this.cameraOff = false;
      this.remoteMuted = false;
      this.remoteCameraOff = false;
      this.mediaConnected = false;
    },
    toggleMute() {
      this.muted = !this.muted;
    },
    toggleCamera() {
      this.cameraOff = !this.cameraOff;
    },
    setRemoteMuted(value: boolean) {
      this.remoteMuted = value;
    },
    setRemoteCameraOff(value: boolean) {
      this.remoteCameraOff = value;
    },
    setEndReason(reason: string) {
      this.endReason = reason;
    },
    setReconnecting(value: boolean) {
      if (value) {
        if (this.phase === 'IN_CALL' || this.phase === 'CONNECTING') {
          this.phase = 'RECONNECTING';
        }
      } else if (this.phase === 'RECONNECTING') {
        this.phase = this.mediaConnected ? 'IN_CALL' : 'CONNECTING';
      }
    },
    startTimer() {
      this.stopTimer();
      this._timer = setInterval(() => {
        this.duration += 1;
      }, 1000);
    },
    stopTimer() {
      if (this._timer) {
        clearInterval(this._timer);
        this._timer = null;
      }
    },
  },
});
