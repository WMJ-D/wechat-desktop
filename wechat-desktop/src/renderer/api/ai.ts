import { API_BASE_URL, http } from '@/services/http';
import { useUserStore } from '@/store/user';
import { router } from '@/router';
import type { ApiResponse } from '@shared/types';

/** AI 助手状态（服务端不返回 API Key） */
export interface AiStatus {
  enabled: boolean;
  configured: boolean;
  available: boolean;
  model: string;
}

/** AI 会话摘要 */
export interface AiConversation {
  id: number;
  title: string;
  createdAt?: string;
  updatedAt?: string;
}

/** 工具执行轨迹 */
export interface AiToolTrace {
  name: string;
  title: string;
  ok: boolean;
  summary: string;
  args?: Record<string, unknown>;
}

/** 页面跳转指令：route=前端路由，chat=打开聊天窗口 */
export interface AiNavigate {
  kind: 'route' | 'chat';
  name?: string;
  title?: string;
  conversationType?: 'PRIVATE' | 'GROUP';
  targetId?: number;
  avatar?: string;
}

/** 消息扩展信息 */
export interface AiMessageMeta {
  trace?: AiToolTrace[];
  navigate?: AiNavigate[];
  refresh?: string[];
}

/** AI 历史消息 */
export interface AiMessageItem {
  id: number;
  role: 'user' | 'assistant';
  content: string;
  meta?: AiMessageMeta | null;
  createdAt?: string;
}

/** 流式对话完成事件 */
export interface AiDonePayload {
  reply: string;
  trace: AiToolTrace[];
  navigate: AiNavigate[];
  refresh: string[];
}

/** 流式对话回调 */
export interface AiStreamHandlers {
  onMeta?: (conversationId: number) => void;
  onDelta?: (content: string) => void;
  onTool?: (tool: AiToolTrace) => void;
  onNavigate?: (nav: AiNavigate) => void;
  onDone?: (payload: AiDonePayload) => void;
  onError?: (message: string) => void;
}

/** AI 助手状态 */
export function getAiStatus(): Promise<AiStatus> {
  return http.get<AiStatus>('/ai/status');
}

/** AI 会话列表 */
export function listAiConversations(): Promise<AiConversation[]> {
  return http.get<AiConversation[]>('/ai/conversations');
}

/** AI 会话详情（含消息列表） */
export function getAiConversation(id: number): Promise<{
  conversation: AiConversation;
  messages: AiMessageItem[];
}> {
  return http.get(`/ai/conversations/${id}`);
}

/** 删除 AI 会话 */
export function deleteAiConversation(id: number): Promise<void> {
  return http.delete<void>(`/ai/conversations/${id}`);
}

/**
 * 流式对话（SSE）。
 *
 * 服务端在未配置 / 参数非法时直接返回 JSON（Result），此时抛出的 Error 携带服务端提示；
 * 正常情况下逐事件回调，直到 done 或 error。
 */
export async function streamAiChat(
  params: { message: string; conversationId?: number | null },
  handlers: AiStreamHandlers,
  signal: AbortSignal,
): Promise<void> {
  const userStore = useUserStore();
  const res = await fetch(`${API_BASE_URL}/ai/chat/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${userStore.token}`,
    },
    body: JSON.stringify({
      message: params.message,
      conversationId: params.conversationId ?? undefined,
    }),
    signal,
  });

  if (res.status === 401) {
    userStore.clearSession();
    void router.push({ name: 'Login' });
    throw new Error('登录已过期，请重新登录');
  }

  const contentType = res.headers.get('content-type') ?? '';
  if (!res.ok || !contentType.includes('text/event-stream')) {
    let message = `请求失败（HTTP ${res.status}）`;
    try {
      const body = (await res.json()) as ApiResponse<unknown>;
      if (body?.message) message = body.message;
    } catch {
      // 非 JSON 响应：保留默认提示
    }
    throw new Error(message);
  }

  if (!res.body) {
    throw new Error('浏览器不支持流式响应');
  }

  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let eventName = 'message';

  const dispatch = (line: string): void => {
    if (!line) return;
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim();
      return;
    }
    if (!line.startsWith('data:')) return;
    let data: unknown;
    try {
      data = JSON.parse(line.slice(5).trim());
    } catch {
      return;
    }
    applyEvent(eventName, data, handlers);
    eventName = 'message';
  };

  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let index = buffer.indexOf('\n');
    while (index >= 0) {
      dispatch(buffer.slice(0, index).replace(/\r$/, ''));
      buffer = buffer.slice(index + 1);
      index = buffer.indexOf('\n');
    }
  }
  if (buffer.trim()) {
    dispatch(buffer.trim());
  }
}

function applyEvent(event: string, data: unknown, handlers: AiStreamHandlers): void {
  if (!data || typeof data !== 'object') return;
  const payload = data as Record<string, unknown>;
  switch (event) {
    case 'meta':
      if (typeof payload.conversationId === 'number') {
        handlers.onMeta?.(payload.conversationId);
      }
      break;
    case 'delta':
      if (typeof payload.content === 'string') {
        handlers.onDelta?.(payload.content);
      }
      break;
    case 'tool':
      handlers.onTool?.(payload as unknown as AiToolTrace);
      break;
    case 'navigate':
      handlers.onNavigate?.(payload as unknown as AiNavigate);
      break;
    case 'done':
      handlers.onDone?.(payload as unknown as AiDonePayload);
      break;
    case 'error':
      handlers.onError?.(
        typeof payload.message === 'string' ? payload.message : 'AI 服务异常',
      );
      break;
    default:
      break;
  }
}
