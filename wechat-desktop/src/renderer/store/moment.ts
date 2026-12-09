import { defineStore } from 'pinia';
import { ElMessage } from 'element-plus';
import {
  listMoments, listUserMoments, publishMoment, deleteMoment, normalizeMoment,
  type MomentInfo, type MomentVisibility,
} from '@/api/moment';

interface State {
  list: MomentInfo[];
  loading: boolean;
  hasMore: boolean;
  publishing: boolean;
  /** 正在查看的某个用户的动态（点击头像 / 昵称进入） */
  userList: MomentInfo[];
  userLoading: boolean;
  userHasMore: boolean;
  /** 当前查看的用户ID */
  viewingUserId: number | null;
}

export const useMomentStore = defineStore('moment', {
  state: (): State => ({
    list: [],
    loading: false,
    hasMore: true,
    publishing: false,
    userList: [],
    userLoading: false,
    userHasMore: true,
    viewingUserId: null,
  }),
  actions: {
    /** 刷新（重新加载第一页） */
    async refresh() {
      this.loading = true;
      try {
        const rows = await listMoments(undefined, 20);
        this.list = rows.map(normalizeMoment);
        this.hasMore = this.list.length >= 20;
      } finally {
        this.loading = false;
      }
    },

    /** 加载更多（游标分页） */
    async loadMore() {
      if (!this.hasMore || this.loading) return;
      const beforeId = this.list[this.list.length - 1]?.id;
      if (!beforeId) return;
      this.loading = true;
      try {
        const more = await listMoments(beforeId, 20);
        this.list.push(...more.map(normalizeMoment));
        this.hasMore = more.length >= 20;
      } finally {
        this.loading = false;
      }
    },

    /**
     * 发布动态
     * @param mediaIds media_asset 数字主键（后端 moment_media.media_id 为 BIGINT）
     * @param mediaTypes 与 mediaIds 一一对应的媒体类型（1图片 2视频）
     * @param visibility 可见范围（1公开 2私密 3部分可见 4不给谁看）
     * @param audienceUserIds 可见范围名单
     */
    async publish(
      text: string,
      mediaIds?: number[],
      mediaTypes?: number[],
      visibility: MomentVisibility = 1,
      audienceUserIds?: number[],
    ) {
      this.publishing = true;
      try {
        await publishMoment(text, mediaIds, mediaTypes, visibility, audienceUserIds);
        ElMessage.success('发布成功');
        await this.refresh();
      } finally {
        this.publishing = false;
      }
    },

    /** 删除动态 */
    async remove(id: number) {
      await deleteMoment(id);
      ElMessage.success('已删除');
      this.list = this.list.filter((m) => m.id !== id);
      this.userList = this.userList.filter((m) => m.id !== id);
    },

    /** 打开某人的动态列表（第一页） */
    async openUserMoments(userId: number) {
      this.viewingUserId = userId;
      this.userLoading = true;
      this.userList = [];
      this.userHasMore = true;
      try {
        const rows = await listUserMoments(userId, undefined, 20);
        this.userList = rows.map(normalizeMoment);
        this.userHasMore = this.userList.length >= 20;
      } finally {
        this.userLoading = false;
      }
    },

    /** 某人的动态：加载更多 */
    async loadMoreUserMoments() {
      if (!this.userHasMore || this.userLoading || this.viewingUserId == null) return;
      const beforeId = this.userList[this.userList.length - 1]?.id;
      if (!beforeId) return;
      this.userLoading = true;
      try {
        const more = await listUserMoments(this.viewingUserId, beforeId, 20);
        this.userList.push(...more.map(normalizeMoment));
        this.userHasMore = more.length >= 20;
      } finally {
        this.userLoading = false;
      }
    },

    /** 关闭某人的动态列表 */
    closeUserMoments() {
      this.viewingUserId = null;
      this.userList = [];
    },
  },
});
