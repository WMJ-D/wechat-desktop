import { wsClient } from './WSClient';
import type { AckPayload, CallSignalPayload, ChatMessagePayload, FriendNotifyPayload, WsEnvelope } from '@shared/types';
import { useChatStore } from '@/store/chat';
import { useFriendStore } from '@/store/friend';
import { useCallStore } from '@/store/call';
import { callManager } from '@/services/call/CallManager';

/**
 * 消息分发器：将 WebSocket 消息路由到对应 Store / Service
 * 在 MainLayout 挂载时调用 init
 */
class MessageDispatcher {
  private initialized = false;
  private unsubs: Array<() => void> = [];

  init(): void {
    if (this.initialized) return;
    this.initialized = true;

    // ACK：消息回执
    this.unsubs.push(wsClient.on('ACK', (e) => this.onAck(e)));

    // 聊天消息
    this.unsubs.push(wsClient.on('CHAT_MESSAGE', (e) => this.onChatMessage(e)));

    // 好友通知
    this.unsubs.push(wsClient.on('FRIEND_NOTIFY', (e) => this.onFriendNotify(e)));

    // 通话信令
    this.unsubs.push(wsClient.on('CALL_SIGNAL', (e) => this.onCallSignal(e)));
  }

  destroy(): void {
    this.unsubs.forEach((u) => u());
    this.unsubs = [];
    this.initialized = false;
  }

  private onAck(envelope: WsEnvelope): void {
    const payload = envelope.payload as AckPayload;
    const chatStore = useChatStore();
    void chatStore.handleAck(payload);
  }

  private onChatMessage(envelope: WsEnvelope): void {
    const chatStore = useChatStore();
    void chatStore.receiveMessage(envelope.payload as ChatMessagePayload & {
      serverMsgId: number;
      senderId: number;
      senderNickname?: string;
      senderAvatar?: string;
      sendTime: number;
    });
    // 收到消息后回 ACK
    const serverMsgId = (envelope.payload as { serverMsgId?: number }).serverMsgId;
    if (serverMsgId) {
      wsClient.send('ACK', { serverMsgId, clientMsgId: envelope.msgId });
    }
  }

  private onFriendNotify(envelope: WsEnvelope): void {
    const payload = envelope.payload as FriendNotifyPayload;
    const friendStore = useFriendStore();
    void friendStore.handleNotify(payload);
  }

  private onCallSignal(envelope: WsEnvelope): void {
    const payload = envelope.payload as CallSignalPayload;
    void callManager.handleSignal(payload);
  }
}

export const messageDispatcher = new MessageDispatcher();