/**
 * 前后端共享契约：WebSocket 消息信封 + 业务类型
 * 与后端 design.md 2.2.1 节保持一致
 */

/** WebSocket 消息类型 */
export type WsMessageType = 'CHAT_MESSAGE' | 'CALL_SIGNAL' | 'FRIEND_NOTIFY' | 'ACK';

/** WebSocket 统一信封 */
export interface WsEnvelope<T = unknown> {
  type: WsMessageType;
  payload: T;
  timestamp: number;
  msgId: string;
}

/** 会话类型 */
export type ConversationType = 'PRIVATE' | 'GROUP';

/** 消息类型 */
export type MsgType =
  | 'TEXT'
  | 'EMOJI'
  | 'VOICE'
  | 'VIDEO'
  | 'FILE'
  | 'CALL'
  | 'MOMENT'
  | 'FORWARD';

/** 消息状态机 */
export type MsgStatus = 'SENDING' | 'SENT' | 'FAILED';

/** 合并转发中的单条消息快照 */
export interface ForwardedMessageSnapshot {
  senderId?: number;
  senderName: string;
  msgType: MsgType;
  content?: string;
  mediaInfo?: MediaInfo;
  sendTime?: number;
  /** 动态分享快照（转发动态卡片时保留） */
  moment?: MessageExtra['moment'];
}

/** 合并转发聊天记录 */
export interface ForwardBundle {
  title: string;
  messages: ForwardedMessageSnapshot[];
}

/** 消息扩展信息：@提及 / 引用 / 合并转发摘要 */
export interface MessageExtra {
  /** @ 到的用户ID列表（群聊） */
  mentions?: number[];
  /** 引用回复的原消息 */
  quote?: {
    clientMsgId?: string;
    serverMsgId?: number;
    sender?: string;
    text?: string;
  };
  /** 合并转发的摘要文案（旧数据兼容） */
  forward?: string;
  /** 合并转发的结构化聊天记录 */
  forwardBundle?: ForwardBundle;
  /** 动态分享卡片快照 */
  moment?: {
    momentId: number;
    authorId?: number;
    authorName?: string;
    text?: string;
    /** 首图 fileUuid，用于卡片缩略图 */
    thumbFileId?: string;
  };
}

/** 聊天消息负载（客户端发送） */
export interface ChatMessagePayload {
  clientMsgId: string;
  conversationType: ConversationType;
  targetId: number;
  msgType: MsgType;
  content?: string;
  mediaInfo?: MediaInfo;
  /** @提及 / 引用等扩展信息 */
  extra?: MessageExtra;
}

/** 媒体信息 */
export interface MediaInfo {
  fileId: string;
  duration?: number;
  fileName?: string;
  fileSize?: number;
  mimeType?: string;
  width?: number;
  height?: number;
}

/** ACK 负载（服务端回执） */
export interface AckPayload {
  clientMsgId: string;
  serverMsgId?: number;
  status: 'SENT' | 'FAILED';
  serverTime: number;
  errorCode?: number;
  errorMsg?: string;
}

/** 好友通知负载 */
export interface FriendNotifyPayload {
  action:
    | 'REQUEST_RECEIVED'
    | 'REQUEST_ACCEPTED'
    | 'REQUEST_REJECTED'
    | 'FRIEND_DELETED'
    | 'GROUP_UPDATED';
  fromUserId?: number;
  fromNickname?: string;
  data?: Record<string, unknown>;
}

/** 通话信令动作（与后端 CallServiceImpl.handleSignal 支持的动作一致） */
export type CallAction =
  | 'INVITE'
  | 'ACCEPT'
  | 'REJECT'
  | 'CANCEL'
  | 'HANGUP'
  | 'BUSY'
  | 'TIMEOUT'
  | 'NETWORK_END'
  | 'SDP_OFFER'
  | 'SDP_ANSWER'
  | 'ICE_CANDIDATE'
  | 'MUTE'
  | 'UNMUTE'
  | 'CAMERA_ON'
  | 'CAMERA_OFF'
  /** 服务端主动下发：呼叫前置校验失败（非好友等） */
  | 'ERROR'
  /** 服务端主动下发：被叫不在线 */
  | 'OFFLINE';

/** 通话类型 */
export type CallType = 'VOICE' | 'VIDEO';

/** 通话信令负载 */
export interface CallSignalPayload {
  action: CallAction;
  callId: string;
  targetUserId?: number;
  callerId?: number;
  callerNickname?: string;
  callType?: CallType;
  data?: unknown;
  /** 服务端 ERROR 信令的错误文案 */
  error?: string;
}

/** 本地消息（SQLite 存储结构） */
export interface LocalMessage {
  clientMsgId: string;
  serverMsgId?: number;
  conversationId: string; // private_${friendId} 或 group_${groupId}
  conversationType: ConversationType;
  senderId: number;
  senderNickname?: string;
  /** 发送者头像 URL（气泡内展示） */
  senderAvatar?: string;
  msgType: MsgType;
  content?: string;
  mediaLocalPath?: string;
  mediaRemoteId?: string;
  mediaInfo?: MediaInfo;
  status: MsgStatus;
  /** 是否已撤回（撤回后内容为占位文案） */
  recalled?: boolean;
  /** @提及 / 引用 / 转发摘要 */
  extra?: MessageExtra;
  sendTime: number; // 服务端时间戳（毫秒）
  createTime: number;
}

/** 本地会话摘要 */
export interface LocalConversation {
  conversationId: string;
  conversationType: ConversationType;
  targetId: number;
  targetName: string;
  targetAvatar?: string;
  lastMsgContent?: string;
  lastMsgTime?: number;
  unreadCount: number;
  status: 'ACTIVE' | 'EXITED' | 'DISSOLVED';
  /** 是否置顶 */
  pinned?: boolean;
}

/** 统一 API 响应 */
export interface ApiResponse<T = unknown> {
  code: number;
  message: string;
  data: T;
}

/** 当前登录用户信息 */
export interface CurrentUser {
  userId: number;
  account: string;
  nickname: string;
  avatar?: string;
}

/** 登录响应数据 */
export interface LoginData {
  token: string;
  userId: number;
  nickname: string;
  account: string;
  avatar?: string;
  wsUrl: string;
}

/** 好友信息 */
export interface FriendInfo {
  userId: number;
  account: string;
  nickname: string;
  avatar?: string;
  groupId: number;
  groupName?: string;
  remark?: string;
  /** 在线状态（来自 WebSocket） */
  online?: boolean;
}

/** 好友分组 */
export interface FriendGroup {
  id: number;
  name: string;
  groupType: 0 | 1; // 0默认 1自定义
  friends: FriendInfo[];
}

/** 好友申请 */
export interface FriendRequest {
  id: number;
  fromUserId: number;
  fromNickname: string;
  fromAccount: string;
  fromAvatar?: string;
  verifyMessage?: string;
  requestStatus: 0 | 1 | 2;
  requestTime: number;
}

/** 云端文件 */
export interface CloudFile {
  id: number;
  fileName: string;
  fileSize: number;
  fileMd5?: string;
  uploadTime: number;
  /** 1本地上传 2聊天转存 3动态附件 */
  sourceType: 1 | 2 | 3;
}

/** 云配额 */
export interface CloudQuota {
  used: number;
  total: number;
}

/**
 * 通话记录类型（后端 CallRecord.callType）
 * 1语音 2视频
 */
export type CallRecordType = 1 | 2;

/**
 * 通话结果（后端 CallRecord.callResult）
 * 1已接通 2拒绝 3取消 4未接听 5忙线 6异常结束
 */
export type CallRecordResult = 1 | 2 | 3 | 4 | 5 | 6;

/**
 * 通话记录
 * 字段与后端 `GET /api/v1/calls/records` 返回的 CallRecord 实体保持一致：
 * 服务端返回 callerId / calleeId / callType(数字) / callResult(数字)，
 * 不返回 peerUserId / direction / peerNickname（对端昵称需前端结合好友列表推导）。
 * 时间字段为后端 LocalDateTime 序列化后的字符串（ISO 格式，可能为空）。
 */
export interface CallRecord {
  id: number;
  callId: string;
  callerId: number;
  calleeId: number;
  callType: CallRecordType;
  callResult: CallRecordResult;
  durationSeconds: number;
  startTime?: string | null;
  endTime?: string | null;
  createTime?: string | null;
}