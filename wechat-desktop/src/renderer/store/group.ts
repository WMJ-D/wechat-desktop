import { defineStore } from 'pinia';
import { ElMessage } from 'element-plus';
import {
  createGroup, exitGroup, dismissGroup, groupMembers, inviteMembers, myGroups,
  type GroupMemberInfo, type GroupSummary,
} from '@/api/group';

interface State {
  /** 我加入的群列表（数据源：后端 GET /groups-chat） */
  groups: GroupSummary[];
  currentGroupId: number | null;
  currentMembers: GroupMemberInfo[];
  loading: boolean;
}

export const useGroupStore = defineStore('group', {
  state: (): State => ({
    groups: [],
    currentGroupId: null,
    currentMembers: [],
    loading: false,
  }),
  getters: {
    isOwner: (s) => {
      // 通过 currentMembers 中本人角色判断（由组件侧设置 userId）
      return (userId: number) =>
        s.currentMembers.find((m) => m.userId === userId)?.memberRole === 0;
    },
    /** 群是否已解散 */
    isDissolved: (s) => (groupId: number) =>
      s.groups.find((g) => g.id === groupId)?.groupStatus === 2,
  },
  actions: {
    /** 加载「我加入的群」列表（后端权威数据，被邀请入群的成员也能看到） */
    async refreshMyGroups(): Promise<GroupSummary[]> {
      this.loading = true;
      try {
        this.groups = await myGroups();
        return this.groups;
      } finally {
        this.loading = false;
      }
    },

    /** 刷新群列表（失败不阻断已完成的主流程，错误已由 http 拦截器提示） */
    async safeRefreshMyGroups(): Promise<void> {
      try {
        await this.refreshMyGroups();
      } catch (e: unknown) {
        // 忽略刷新失败
      }
    },

    /** 创建群聊 */
    async create(name: string, memberIds: number[]): Promise<number> {
      const { groupId } = await createGroup(name, memberIds);
      ElMessage.success('创建成功');
      await this.safeRefreshMyGroups();
      return groupId;
    },

    /** 加载群成员 */
    async loadMembers(groupId: number) {
      const members = await groupMembers(groupId);
      this.currentMembers = members;
      this.currentGroupId = groupId;
    },

    /** 邀请成员 */
    async invite(groupId: number, userIds: number[]) {
      await inviteMembers(groupId, userIds);
      ElMessage.success('已邀请');
      await this.loadMembers(groupId);
      // 成员数变化，刷新群列表
      await this.safeRefreshMyGroups();
    },

    /** 退群 */
    async exit(groupId: number) {
      await exitGroup(groupId);
      ElMessage.success('已退出群聊');
      // 本地先移除，再以服务端列表为准刷新
      this.remove(groupId);
      await this.safeRefreshMyGroups();
    },

    /** 解散群 */
    async dismiss(groupId: number) {
      await dismissGroup(groupId);
      ElMessage.success('群聊已解散');
      // 群主解散后仍在群列表中（后端保留群主成员身份），标记为已解散
      const g = this.groups.find((x) => x.id === groupId);
      if (g) g.groupStatus = 2;
      await this.safeRefreshMyGroups();
    },

    /** 添加或更新群（收到通知时调用） */
    upsert(group: GroupSummary) {
      const idx = this.groups.findIndex((g) => g.id === group.id);
      if (idx >= 0) this.groups[idx] = group;
      else this.groups.unshift(group);
    },

    /** 移除群（被踢/解散） */
    remove(groupId: number) {
      this.groups = this.groups.filter((g) => g.id !== groupId);
    },
  },
});
