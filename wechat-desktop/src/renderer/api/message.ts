import type { AxiosRequestConfig } from 'axios';
import { request } from '@/services/http';
import type { MediaInfo, MessageExtra, MsgType } from '@shared/types';

/** 历史消息视图（与后端 MessageVO 对应） */
export interface MessageHistoryItem {
  serverMsgId?: number;
  clientMsgId: string;
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  senderId: number;
  senderNickname?: string;
  senderAvatar?: string;
  msgType: MsgType;
  content?: string;
  mediaInfo?: MediaInfo;
  sendTime: number;
  recalled?: boolean;
  extra?: MessageExtra;
}

/** 历史记录分类（与后端 /messages/records 的 category 对应） */
export type MessageRecordCategory =
  | 'ALL'
  | 'FILE'
  | 'IMAGE_VIDEO'
  | 'LINK'
  | 'MUSIC'
  | 'MINIAPP'
  | 'CHANNEL'
  | 'DATE'
  | 'MEMBER';

/**
 * 撤回消息
 * 服务端校验：仅发送者本人、发送后 2 分钟内；撤回后双方均展示占位文案
 */
export function recallMessage(clientMsgId: string): Promise<void> {
  return request<void>({
    url: '/messages/recall',
    method: 'POST',
    data: { clientMsgId },
  });
}

/**
 * 转发已有消息：服务端按 serverMsgId 复制内容与媒体。
 * 图片/文件类消息不再依赖前端携带的 mediaInfo，避免转发失败。
 */
export function forwardMessage(params: {
  sourceMsgId: number;
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
}): Promise<void> {
  return request<void>({
    url: '/messages/forward',
    method: 'POST',
    data: params,
  });
}

/**
 * 拉取服务端历史消息（游标分页）
 *
 * - conversationType：PRIVATE / GROUP
 * - targetId：私聊为对方 userId，群聊为群 id
 * - beforeMsgId：游标，服务端消息 id；不传表示取最新一页
 *
 * 说明：请求带 silent 标记，后台补齐历史失败时不弹网络错误提示，
 * 由调用方按业务语义决定如何提示用户。
 */
export function fetchMessageHistory(params: {
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  beforeMsgId?: number;
  limit?: number;
}): Promise<MessageHistoryItem[]> {
  const config = {
    url: '/messages/history',
    method: 'GET',
    params: {
      conversationType: params.conversationType,
      targetId: params.targetId,
      beforeMsgId: params.beforeMsgId,
      limit: params.limit ?? 50,
    },
    silent: true,
  } as AxiosRequestConfig;
  return request<MessageHistoryItem[]>(config);
}

/**
 * 按天窗口拉取历史消息：一次取 2 天，滚动继续往前。
 *
 * @param anchorTime 锚点（毫秒），本轮返回 [anchorTime - spanDays, anchorTime)
 */
export function fetchMessageWindow(params: {
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  anchorTime?: number;
  spanDays?: number;
  limit?: number;
}): Promise<MessageHistoryItem[]> {
  const config = {
    url: '/messages/window',
    method: 'GET',
    params: {
      conversationType: params.conversationType,
      targetId: params.targetId,
      anchorTime: params.anchorTime,
      spanDays: params.spanDays ?? 2,
      limit: params.limit ?? 500,
    },
    silent: true,
  } as AxiosRequestConfig;
  return request<MessageHistoryItem[]>(config);
}

/**
 * 历史聊天记录分类检索（文件 / 图片与视频 / 链接 / 日期 / 群成员 …）
 */
export function fetchMessageRecords(params: {
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  category: MessageRecordCategory;
  keyword?: string;
  senderId?: number;
  date?: string;
  beforeId?: number;
  limit?: number;
}): Promise<MessageHistoryItem[]> {
  const config = {
    url: '/messages/records',
    method: 'GET',
    params: {
      conversationType: params.conversationType,
      targetId: params.targetId,
      category: params.category,
      keyword: params.keyword || undefined,
      senderId: params.senderId,
      date: params.date,
      beforeId: params.beforeId,
      limit: params.limit ?? 30,
    },
    silent: true,
  } as AxiosRequestConfig;
  return request<MessageHistoryItem[]>(config);
}
