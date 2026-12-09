/**
 * 用户资料 API
 *
 * 接口契约（后端 /api/v1/users/*）：
 *   GET  /users/profile  → { userId, account, nickname, avatar, phone, createTime }
 *   PUT  /users/profile  → { nickname?, phone? }  返回同上
 *   POST /users/avatar   → multipart(file) 返回 { avatar: "<可访问URL>" }
 */
import { http } from '@/services/http';

export interface UserProfile {
  userId: number;
  account: string;
  nickname: string;
  avatar?: string;
  /** 绑定手机号；未绑定为 null */
  phone?: string | null;
  createTime?: number;
}

export interface UpdateProfileParams {
  nickname?: string;
  /** 传空字符串表示解绑手机号 */
  phone?: string;
}

export function getProfile(): Promise<UserProfile> {
  return http.get<UserProfile>('/users/profile');
}

export function updateProfile(params: UpdateProfileParams): Promise<UserProfile> {
  return http.put<UserProfile>('/users/profile', params);
}

/**
 * 上传头像
 * 后端限定图片类型且大小上限，返回可直接用于 <img src> 的地址
 */
export function uploadAvatar(file: File | Blob, fileName?: string): Promise<{ avatar: string }> {
  const form = new FormData();
  form.append('file', file, fileName);
  return http.upload<{ avatar: string }>('/users/avatar', form);
}

/** 用户资料卡（聊天里点头像/昵称） */
export interface UserCard {
  userId: number;
  account: string;
  nickname: string;
  avatar?: string | null;
  phone?: string | null;
  remark?: string | null;
  friend: boolean;
  self: boolean;
  commonGroups: string[];
  commonGroupCount: number;
  momentCount: number;
  momentThumbs: string[];
}

export function getUserCard(userId: number): Promise<UserCard> {
  return http.get<UserCard>(`/users/${userId}/card`);
}
