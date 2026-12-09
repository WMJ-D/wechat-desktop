import { http } from '@/services/http';

/** 服务端会话摘要（与后端 ConversationSummaryVO 对齐） */
export interface ConversationSummary {
  /** 会话ID：private_<对方userId> / group_<群id> */
  conversationId: string;
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  targetName: string;
  targetAvatar?: string;
  lastMsgContent?: string;
  lastMsgId?: number;
  /** 最后消息时间（毫秒时间戳） */
  lastMsgTime?: number;
  unreadCount: number;
  status: 'ACTIVE' | 'EXITED' | 'DISSOLVED';
}

export interface ConversationReadResult {
  conversationId: string;
  unreadCount: number;
  unreadTotal: number;
}

export interface UnreadTotalResult {
  unreadTotal: number;
}

/** 拉取当前用户的会话摘要列表（含服务端计算的未读数） */
export function listConversations(): Promise<ConversationSummary[]> {
  return http.get<ConversationSummary[]>('/conversations');
}

/** 标记会话已读：推进服务端已读水位线 */
export function markConversationRead(
  conversationId: string,
): Promise<ConversationReadResult> {
  return http.post<ConversationReadResult>(
    `/conversations/${encodeURIComponent(conversationId)}/read`,
  );
}

/** 未读总数（侧栏角标） */
export function getUnreadTotal(): Promise<UnreadTotalResult> {
  return http.get<UnreadTotalResult>('/conversations/unread-total');
}
