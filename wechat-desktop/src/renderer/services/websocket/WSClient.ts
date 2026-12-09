import { v4 as uuidv4 } from 'uuid';
import type { WsEnvelope } from '@shared/types';

type MessageHandler = (envelope: WsEnvelope) => void;
type StatusHandler = (status: 'CONNECTING' | 'OPEN' | 'CLOSED' | 'RECONNECTING') => void;

/**
 * WebSocket 客户端：30s 心跳、指数退避重连、消息分发、ACK 处理
 */
class WSClient {
  private ws: WebSocket | null = null;
  private url = '';
  private token = '';
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private reconnectAttempts = 0;
  private readonly maxReconnectAttempts = 10;
  private manualClose = false;
  private handlers = new Map<string, Set<MessageHandler>>();
  private statusHandlers = new Set<StatusHandler>();

  connect(url: string, token: string): void {
    this.url = url;
    this.token = token;
    this.manualClose = false;
    this.doConnect();
  }

  private doConnect(): void {
    if (this.ws && (this.ws.readyState === WebSocket.OPEN || this.ws.readyState === WebSocket.CONNECTING)) {
      return;
    }
    this.notifyStatus(this.reconnectAttempts > 0 ? 'RECONNECTING' : 'CONNECTING');
    const fullUrl = `${this.url}?token=${encodeURIComponent(this.token)}`;
    try {
      this.ws = new WebSocket(fullUrl);
    } catch (e) {
      console.error('WebSocket 创建失败', e);
      this.scheduleReconnect();
      return;
    }

    this.ws.onopen = () => {
      console.log('WebSocket 已连接');
      this.reconnectAttempts = 0;
      this.notifyStatus('OPEN');
      this.startHeartbeat();
    };

    this.ws.onmessage = (event) => {
      try {
        const envelope = JSON.parse(event.data as string) as WsEnvelope;
        this.dispatch(envelope);
      } catch (e) {
        console.warn('解析 WebSocket 消息失败', e);
      }
    };

    this.ws.onerror = (event) => {
      console.warn('WebSocket 错误', event);
    };

    this.ws.onclose = () => {
      console.log('WebSocket 已关闭');
      this.stopHeartbeat();
      this.notifyStatus('CLOSED');
      if (!this.manualClose) {
        this.scheduleReconnect();
      }
    };
  }

  disconnect(): void {
    this.manualClose = true;
    this.stopHeartbeat();
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.ws) {
      try {
        this.ws.close();
      } catch {
        // ignore
      }
      this.ws = null;
    }
  }

  send<T>(type: string, payload: T): boolean {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) {
      console.warn('WebSocket 未连接，无法发送消息');
      return false;
    }
    const envelope: WsEnvelope<T> = {
      type: type as WsEnvelope['type'],
      payload,
      timestamp: Date.now(),
      msgId: uuidv4(),
    };
    try {
      this.ws.send(JSON.stringify(envelope));
      return true;
    } catch (e) {
      console.error('发送失败', e);
      return false;
    }
  }

  /** 注册消息处理器 */
  on(type: string, handler: MessageHandler): () => void {
    if (!this.handlers.has(type)) {
      this.handlers.set(type, new Set());
    }
    this.handlers.get(type)!.add(handler);
    return () => this.off(type, handler);
  }

  off(type: string, handler: MessageHandler): void {
    this.handlers.get(type)?.delete(handler);
  }

  onStatus(handler: StatusHandler): () => void {
    this.statusHandlers.add(handler);
    return () => this.statusHandlers.delete(handler);
  }

  private dispatch(envelope: WsEnvelope): void {
    const set = this.handlers.get(envelope.type);
    if (set) {
      set.forEach((h) => {
        try {
          h(envelope);
        } catch (e) {
          console.error('消息处理器异常', e);
        }
      });
    }
    // 通用 * 监听
    const wildcard = this.handlers.get('*');
    wildcard?.forEach((h) => h(envelope));
  }

  private notifyStatus(status: 'CONNECTING' | 'OPEN' | 'CLOSED' | 'RECONNECTING'): void {
    this.statusHandlers.forEach((h) => h(status));
  }

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (this.ws?.readyState === WebSocket.OPEN) {
        this.send('PING', {});
      }
    }, 30000);
  }

  private stopHeartbeat(): void {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private scheduleReconnect(): void {
    if (this.manualClose) return;
    if (this.reconnectAttempts >= this.maxReconnectAttempts) {
      console.error('WebSocket 重连已达上限');
      return;
    }
    // 指数退避：1s, 2s, 4s, 8s ... 最大 30s
    const delay = Math.min(30000, 1000 * Math.pow(2, this.reconnectAttempts));
    this.reconnectAttempts += 1;
    console.log(`WebSocket ${delay}ms 后第 ${this.reconnectAttempts} 次重连`);
    this.reconnectTimer = setTimeout(() => this.doConnect(), delay);
  }

  get isConnected(): boolean {
    return this.ws?.readyState === WebSocket.OPEN;
  }
}

export const wsClient = new WSClient();