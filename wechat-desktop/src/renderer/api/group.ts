import { http } from '@/services/http';

export interface ChatGroupInfo {
  id: number;
  name: string;
  ownerId: number;
  avatar?: string;
  /** 群公告 */
  notice?: string | null;
  /** 允许群内非好友成员直接聊天：0关闭 1开启 */
  allowNonFriendChat?: 0 | 1;
  groupStatus: 1 | 2;
  createTime: number;
}

export interface GroupMemberInfo {
  id?: number;
  groupId?: number;
  userId: number;
  /** 0群主 1普通成员 2管理员 */
  memberRole: 0 | 1 | 2;
  memberStatus?: 1 | 2;
  joinTime?: number;
  nickname?: string;
  avatar?: string;
  /** 好友备注（非好友为空） */
  remark?: string;
  /** 我在本群的昵称 */
  groupNickname?: string;
  /** 是否我的好友 */
  friend?: boolean;
}

/**
 * 群摘要（后端 GroupSummaryVO）
 * 数据源：GET /api/v1/groups-chat —— 我加入的群（含被邀请入群的成员）
 */
export interface GroupSummary {
  id: number;
  name: string;
  /** 群主用户ID */
  ownerId: number;
  avatar?: string;
  /** 1正常 2已解散 */
  groupStatus: 1 | 2;
  /** 在群成员数（含群主） */
  memberCount: number;
  /** 本人入群时间（后端 LocalDateTime，ISO 字符串） */
  joinTime?: string;
}

/** 群设置视图（GET /groups-chat/{id}/settings） */
export interface GroupSettings {
  groupId: number;
  name: string;
  ownerId: number;
  avatar?: string;
  notice?: string | null;
  allowNonFriendChat: 0 | 1;
  groupStatus: 1 | 2;
  memberCount: number;
  /** 我的角色：0群主 1普通成员 2管理员 */
  myRole: 0 | 1 | 2;
  myGroupNickname?: string | null;
  members: GroupMemberInfo[];
}

export function createGroup(name: string, memberIds: number[]) {
  return http.post<{ groupId: number }>('/groups-chat', { name, memberIds });
}

/** 我加入的群列表（群列表的权威数据源） */
export function myGroups() {
  return http.get<GroupSummary[]>('/groups-chat');
}

export function groupDetail(groupId: number) {
  return http.get<ChatGroupInfo>(`/groups-chat/${groupId}`);
}

export function groupMembers(groupId: number) {
  return http.get<GroupMemberInfo[]>(`/groups-chat/${groupId}/members`);
}

export function inviteMembers(groupId: number, userIds: number[]) {
  return http.post(`/groups-chat/${groupId}/members`, { userIds });
}

export function exitGroup(groupId: number) {
  return http.delete(`/groups-chat/${groupId}/exit`);
}

export function dismissGroup(groupId: number) {
  return http.delete(`/groups-chat/${groupId}/dismiss`);
}

// ============================================================
//  群设置
// ============================================================

export function groupSettings(groupId: number) {
  return http.get<GroupSettings>(`/groups-chat/${groupId}/settings`);
}

/** 更新群设置（传 undefined 表示不修改；空串表示清空公告 / 群昵称） */
export function updateGroupSettings(
  groupId: number,
  payload: {
    name?: string;
    notice?: string;
    allowNonFriendChat?: 0 | 1;
    myGroupNickname?: string;
  },
) {
  return http.put<void>(`/groups-chat/${groupId}/settings`, payload);
}

/** 设置 / 取消管理员（仅群主） */
export function setGroupAdmin(groupId: number, userId: number, admin: boolean) {
  return http.put<void>(
    `/groups-chat/${groupId}/members/${userId}/admin?admin=${admin ? 'true' : 'false'}`,
  );
}

/** 移除群成员 */
export function removeGroupMember(groupId: number, userId: number) {
  return http.delete<void>(`/groups-chat/${groupId}/members/${userId}`);
}

/** 添加成员（允许非好友） */
export function addGroupMembers(groupId: number, userIds: number[]) {
  return http.post<void>(`/groups-chat/${groupId}/members/add`, { userIds });
}
