import { http } from '@/services/http';

/** 动态媒体类型：1图片 2视频（与后端 MomentMedia.mediaType 一致） */
export type MomentMediaType = 1 | 2;

/**
 * 好友动态
 *
 * 与后端 `GET /api/v1/moments` 的返回保持一致：
 * - 后端当前返回裸 Moment 实体，仅含 id / authorId / text / momentStatus / publishTime
 * - authorNickname、authorAvatar、mediaList 需要后端补充 MomentVO 后才会返回，
 *   前端在缺失时回退到本地好友列表 / 占位提示
 * - publishTime 为后端 LocalDateTime 序列化后的字符串（ISO 格式）
 */
export interface MomentInfo {
  id: number;
  authorId: number;
  /** 后端 MomentVO 补齐后返回 */
  authorNickname?: string;
  /** 后端 MomentVO 补齐后返回 */
  authorAvatar?: string;
  text?: string;
  /** 1正常 2已删除 */
  momentStatus?: number;
  /** 发布时间（后端 ISO 字符串，前端会归一化为毫秒时间戳） */
  publishTime: string | number;
  /** 后端 MomentVO 补齐后返回 */
  mediaList?: MomentMediaInfo[];
  /** 1公开 2私密 3部分可见 4不给谁看 */
  visibility?: MomentVisibility;
  /** 可见范围名单（部分可见 / 不给谁看） */
  audienceUserIds?: number[];
  /** 当前用户是否已点赞 */
  liked?: boolean;
  likeCount?: number;
  commentCount?: number;
  shareCount?: number;
  /** 最新评论（最多 3 条） */
  comments?: MomentCommentInfo[];
}

/** 动态评论 */
export interface MomentCommentInfo {
  id: number;
  userId: number;
  nickname: string;
  avatar?: string;
  content: string;
  replyToUserId?: number;
  replyToName?: string;
  createTime: number;
}

/** 动态可见范围：1公开 2私密 3部分可见 4不给谁看 */
export type MomentVisibility = 1 | 2 | 3 | 4;

/**
 * 动态媒体项
 *
 * - mediaId：media_asset 主键（后端 moment_media.media_id 为 BIGINT，关联数字主键）
 * - fileUuid：media_asset.file_uuid，用于拼接下载地址
 */
export interface MomentMediaInfo {
  mediaId: number;
  mediaType: MomentMediaType;
  fileUuid?: string;
  fileName?: string;
  mimeType?: string;
}

/**
 * 媒体上传结果
 *
 * 后端 `POST /api/v1/media/upload` 目前只返回 fileId（media_asset.file_uuid 字符串），
 * 发布动态需要的是 media_asset 数字主键（moment_media.media_id 为 BIGINT），
 * 因此后端需在上传响应中补充 mediaId；此处为可选字段，缺失时前端会阻止发布带媒体的动态。
 */
export interface MomentMediaUploadResult {
  fileId: string;
  mediaId?: number;
}

/** 发布动态（mediaIds 为 media_asset 数字主键，mediaTypes 与其一一对应） */
export function publishMoment(
  text: string,
  mediaIds?: number[],
  mediaTypes?: number[],
  visibility?: MomentVisibility,
  audienceUserIds?: number[],
) {
  return http.post<{ momentId: number }>('/moments', {
    text,
    mediaIds,
    mediaTypes,
    visibility,
    audienceUserIds,
  });
}

export function listMoments(beforeId?: number, limit = 20) {
  return http.get<MomentInfo[]>('/moments', { beforeId, limit });
}

/** 查看某个用户的动态（点击头像 / 昵称） */
export function listUserMoments(userId: number, beforeId?: number, limit = 20) {
  return http.get<MomentInfo[]>(`/moments/user/${userId}`, { beforeId, limit });
}

export function deleteMoment(id: number) {
  return http.delete(`/moments/${id}`);
}

/** 单条动态详情（聊天中点击分享卡片进入） */
export function getMoment(id: number) {
  return http.get<MomentInfo>(`/moments/${id}`);
}

/** 发布后修改可见范围（仅作者） */
export function updateMomentVisibility(
  id: number,
  visibility: MomentVisibility,
  audienceUserIds?: number[],
) {
  return http.put(`/moments/${id}/visibility`, { visibility, audienceUserIds });
}

/** 点赞 / 取消点赞 */
export function toggleMomentLike(id: number) {
  return http.post<{ liked: boolean }>(`/moments/${id}/like`);
}

/** 评论列表（时间正序） */
export function listMomentComments(id: number, beforeId?: number, limit = 20) {
  return http.get<MomentCommentInfo[]>(`/moments/${id}/comments`, { beforeId, limit });
}

/** 发表评论 */
export function addMomentComment(id: number, content: string, replyToUserId?: number) {
  return http.post<MomentCommentInfo>(`/moments/${id}/comments`, { content, replyToUserId });
}

/**
 * 归一化后端返回值：publishTime 为 LocalDateTime 序列化的 ISO 字符串，
 * 统一转换为毫秒时间戳，便于前端展示相对时间。
 */
export function normalizeMoment(moment: MomentInfo): MomentInfo {
  return { ...moment, publishTime: toTimestamp(moment.publishTime) };
}

/** ISO 字符串 / 毫秒时间戳 → 毫秒时间戳 */
function toTimestamp(value: string | number | null | undefined): number {
  if (typeof value === 'number') return value;
  if (!value) return Date.now();
  const normalized = value.includes('T') ? value : value.replace(' ', 'T');
  const ts = new Date(normalized).getTime();
  return Number.isNaN(ts) ? Date.now() : ts;
}
