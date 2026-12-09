import { http } from '@/services/http';
import type { FriendGroup, FriendRequest } from '@shared/types';
import type { UserSearchVO } from './types';

export type { UserSearchVO } from './types';

export function searchUser(keyword: string, type: 'account' | 'nickname') {
  return http.get<UserSearchVO[]>('/friends/search', { keyword, type });
}

export function listFriends() {
  return http.get<FriendGroup[]>('/friends');
}

export function sendFriendRequest(targetUserId: number, message?: string) {
  return http.post<{ requestId: number }>('/friends/requests', { targetUserId, message });
}

export function listPendingRequests() {
  return http.get<FriendRequest[]>('/friends/requests/pending');
}

export function handleFriendRequest(requestId: number, action: 'ACCEPT' | 'REJECT') {
  return http.put(`/friends/requests/${requestId}`, { action });
}

export function deleteFriend(friendUserId: number) {
  return http.delete(`/friends/${friendUserId}`);
}

export function createGroup(name: string) {
  return http.post<{ groupId: number }>('/groups', { name });
}

export function renameGroup(groupId: number, name: string) {
  return http.put(`/groups/${groupId}`, { name });
}

export function deleteGroup(groupId: number) {
  return http.delete(`/groups/${groupId}`);
}

export function moveFriendToGroup(friendUserId: number, groupId: number) {
  return http.put(`/friends/${friendUserId}/group`, { groupId });
}

/** 设置好友备注（仅自己可见，≤64 字；空串表示清除） */
export function updateFriendRemark(friendUserId: number, remark: string) {
  return http.put(`/friends/${friendUserId}/remark`, { remark });
}