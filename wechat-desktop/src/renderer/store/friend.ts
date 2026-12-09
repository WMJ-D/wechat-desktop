import { defineStore } from 'pinia';
import type { FriendGroup, FriendRequest, FriendNotifyPayload } from '@shared/types';
import { listFriends, listPendingRequests, updateFriendRemark } from '@/api/friend';
import { useGroupStore } from './group';

/** 在线状态轮询间隔：服务端不推送上下线事件，靠定时刷新好友列表获取 */
const PRESENCE_INTERVAL_MS = 30_000;

/** 在线状态轮询定时器（模块级，store 为单例） */
let presenceTimer: ReturnType<typeof setInterval> | null = null;

interface State {
  groups: FriendGroup[];
  pendingRequests: FriendRequest[];
  loading: boolean;
}

export const useFriendStore = defineStore('friend', {
  state: (): State => ({
    groups: [],
    pendingRequests: [],
    loading: false,
  }),
  getters: {
    totalFriends: (s) => s.groups.reduce((sum, g) => sum + g.friends.length, 0),
    pendingCount: (s) => s.pendingRequests.length,
    allFriends: (s) => s.groups.flatMap((g) => g.friends),
  },
  actions: {
    async refresh() {
      this.loading = true;
      try {
        this.groups = await listFriends();
      } finally {
        this.loading = false;
      }
    },

    /**
     * 静默刷新好友列表：用于在线状态轮询，
     * 不触发 loading 状态，失败时保留上一次的好友列表。
     */
    async refreshSilent(): Promise<void> {
      try {
        this.groups = await listFriends();
      } catch {
        // 刷新失败保留旧数据
      }
    },

    /** 启动在线状态轮询 */
    startPresencePolling(): void {
      if (presenceTimer) return;
      void this.refreshSilent();
      presenceTimer = setInterval(() => {
        void this.refreshSilent();
      }, PRESENCE_INTERVAL_MS);
    },

    /** 停止在线状态轮询 */
    stopPresencePolling(): void {
      if (presenceTimer) {
        clearInterval(presenceTimer);
        presenceTimer = null;
      }
    },
    async refreshPending() {
      this.pendingRequests = await listPendingRequests();
    },
    /** 处理好友通知（来自 WebSocket） */
    async handleNotify(payload: FriendNotifyPayload) {
      switch (payload.action) {
        case 'REQUEST_RECEIVED':
          await this.refreshPending();
          break;
        case 'REQUEST_ACCEPTED':
        case 'REQUEST_REJECTED':
        case 'FRIEND_DELETED':
          await this.refresh();
          await this.refreshPending();
          break;
        case 'GROUP_UPDATED':
          // 群成员变化 / 群解散：刷新「我加入的群」列表
          // 注：group store 不依赖 friend store，此处引入不会形成循环依赖
          await useGroupStore().refreshMyGroups().catch(() => undefined);
          break;
        default:
          break;
      }
    },
    findFriend(userId: number) {
      return this.allFriends.find((f) => f.userId === userId);
    },

    /**
     * 好友显示名：备注优先，其次昵称。
     * 聊天会话标题、消息发送者、@ 选择器统一走这里，避免各处各写一套。
     */
    displayName(userId: number, fallback?: string): string {
      const friend = this.allFriends.find((f) => f.userId === userId);
      if (friend) return friend.remark || friend.nickname;
      return fallback || '';
    },

    /** 设置好友备注（仅自己可见，空串清除） */
    async setRemark(friendUserId: number, remark: string): Promise<void> {
      await updateFriendRemark(friendUserId, remark);
      const target = this.allFriends.find((f) => f.userId === friendUserId);
      if (target) target.remark = remark || undefined;
    },
  },
});