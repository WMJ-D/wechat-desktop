<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import { Search, Plus, Delete, FolderAdd } from '@element-plus/icons-vue';
import { useFriendStore } from '@/store/friend';
import { useChatStore } from '@/store/chat';
import {
  searchUser, sendFriendRequest, handleFriendRequest, deleteFriend,
  createGroup, renameGroup, deleteGroup, moveFriendToGroup,
} from '@/api/friend';
import type { UserSearchVO } from '@/api/types';
import type { FriendInfo } from '@shared/types';
import { showPrompt, showDangerConfirm } from '@/utils/dialog';
import UserAvatar from '@/components/global/UserAvatar.vue';

const friendStore = useFriendStore();
const chatStore = useChatStore();
const router = useRouter();
const keyword = ref('');
const searchType = ref<'account' | 'nickname'>('account');
const searchResults = ref<UserSearchVO[]>([]);
const searching = ref(false);
const activeTab = ref('friends');

onMounted(async () => {
  await Promise.all([friendStore.refresh(), friendStore.refreshPending()]);
});

async function onSearch(): Promise<void> {
  if (!keyword.value.trim()) {
    ElMessage.warning('请输入搜索关键字');
    return;
  }
  searching.value = true;
  try {
    searchResults.value = await searchUser(keyword.value.trim(), searchType.value);
  } finally {
    searching.value = false;
  }
}

async function onSendRequest(target: UserSearchVO): Promise<void> {
  const msg = await showPrompt('发送好友申请', `向 ${target.nickname} 发送好友申请`, {
    placeholder: '验证说明（可选，≤100字）',
    maxLength: 100,
  });
  if (msg === null) return;
  try {
    await sendFriendRequest(target.userId, msg || undefined);
    ElMessage.success('申请已发送');
    await onSearch();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '发送失败');
  }
}

async function onHandle(requestId: number, action: 'ACCEPT' | 'REJECT'): Promise<void> {
  await handleFriendRequest(requestId, action);
  ElMessage.success(action === 'ACCEPT' ? '已同意' : '已拒绝');
  await Promise.all([friendStore.refresh(), friendStore.refreshPending()]);
}

async function onDeleteFriend(friend: FriendInfo): Promise<void> {
  const ok = await showDangerConfirm(
    '删除好友',
    `确定删除好友 ${friend.nickname} 吗？本地聊天记录将保留。`,
  );
  if (!ok) return;
  await deleteFriend(friend.userId);
  ElMessage.success('已删除');
  await friendStore.refresh();
}

async function onCreateGroup(): Promise<void> {
  const name = await showPrompt('新建分组', '请输入分组名称', { maxLength: 20 });
  if (!name) return;
  try {
    await createGroup(name);
    ElMessage.success('创建成功');
    await friendStore.refresh();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message);
  }
}

async function onRenameGroup(groupId: number, currentName: string): Promise<void> {
  const name = await showPrompt('重命名分组', '请输入新名称', {
    defaultValue: currentName,
    maxLength: 20,
  });
  if (!name || name === currentName) return;
  try {
    await renameGroup(groupId, name);
    ElMessage.success('重命名成功');
    await friendStore.refresh();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message);
  }
}

async function onDeleteGroup(groupId: number): Promise<void> {
  const ok = await showDangerConfirm('删除分组', '删除后，该分组下的好友将移动到默认分组。');
  if (!ok) return;
  try {
    await deleteGroup(groupId);
    ElMessage.success('已删除');
    await friendStore.refresh();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message);
  }
}

async function onMoveFriend(friend: FriendInfo): Promise<void> {
  const options = friendStore.groups
    .filter((g) => g.id !== friend.groupId)
    .map((g) => `${g.id}:${g.name}`)
    .join('\n');
  const input = await ElMessageBox.prompt(
    `请选择目标分组（输入分组ID）\n${options}`,
    '移动分组',
    { confirmButtonText: '确定', cancelButtonText: '取消' },
  ).catch(() => null);
  if (!input) return;
  const gid = Number(input.value);
  if (!gid) {
    ElMessage.warning('分组ID非法');
    return;
  }
  await moveFriendToGroup(friend.userId, gid);
  ElMessage.success('已移动');
  await friendStore.refresh();
}

/** 点击好友进入与该好友的私聊会话 */
async function onOpenChat(friend: FriendInfo): Promise<void> {
  try {
    await chatStore.openPrivateChat({
      userId: friend.userId,
      nickname: friend.remark || friend.nickname,
      avatar: friend.avatar,
    });
    void router.push({ name: 'Chat' });
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '打开会话失败');
  }
}

/** 设置好友备注（备注优先展示，空串清除） */
async function onEditRemark(friend: FriendInfo): Promise<void> {
  const remark = await showPrompt(
    '设置备注',
    `为「${friend.nickname}」设置备注（仅自己可见，留空可清除）`,
    {
      defaultValue: friend.remark ?? '',
      maxLength: 64,
      placeholder: '请输入备注名',
    },
  );
  if (remark === null) return;
  try {
    await friendStore.setRemark(friend.userId, remark.trim());
    ElMessage.success(remark.trim() ? '备注已保存' : '备注已清除');
    await friendStore.refresh();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '设置备注失败');
  }
}
</script>

<template>
  <div class="friends-page">
    <el-tabs v-model="activeTab" class="tabs">
      <el-tab-pane label="好友列表" name="friends">
        <div class="toolbar">
          <el-button type="primary" :icon="FolderAdd" @click="onCreateGroup">新建分组</el-button>
        </div>
        <el-collapse>
          <el-collapse-item v-for="g in friendStore.groups" :key="g.id">
            <template #title>
              <div class="group-title">
                <span>{{ g.name }}（{{ g.friends.length }}）</span>
                <div v-if="g.groupType === 1" class="group-actions" @click.stop>
                  <el-button text size="small" @click="onRenameGroup(g.id, g.name)">重命名</el-button>
                  <el-button text size="small" type="danger" @click="onDeleteGroup(g.id)">删除</el-button>
                </div>
              </div>
            </template>
            <div
              v-for="f in g.friends"
              :key="f.userId"
              class="friend-item clickable"
              @click="onOpenChat(f)"
            >
              <UserAvatar :src="f.avatar" :name="f.remark || f.nickname" :seed="f.userId" :size="36" />
              <div class="flex-1">
                <div class="friend-name">
                  {{ f.remark || f.nickname }}
                  <span v-if="f.remark" class="friend-nick">（{{ f.nickname }}）</span>
                </div>
                <div class="friend-account">{{ f.account }}</div>
              </div>
              <el-tag v-if="f.online" type="success" size="small">在线</el-tag>
              <el-button text size="small" @click.stop="onEditRemark(f)">备注</el-button>
              <el-button text size="small" @click.stop="onMoveFriend(f)">移动分组</el-button>
              <el-button text size="small" type="danger" :icon="Delete" @click.stop="onDeleteFriend(f)" />
            </div>
            <el-empty v-if="g.friends.length === 0" description="暂无好友" :image-size="40" />
          </el-collapse-item>
        </el-collapse>
      </el-tab-pane>

      <el-tab-pane name="search">
        <template #label>
          <el-icon><Search /></el-icon> 添加好友
        </template>
        <div class="search-bar">
          <el-radio-group v-model="searchType">
            <el-radio-button value="account">按账号</el-radio-button>
            <el-radio-button value="nickname">按昵称</el-radio-button>
          </el-radio-group>
          <el-input v-model="keyword" placeholder="请输入关键字" clearable @keyup.enter="onSearch">
            <template #append>
              <el-button :icon="Search" :loading="searching" @click="onSearch" />
            </template>
          </el-input>
        </div>
        <div class="search-results">
          <div v-for="u in searchResults" :key="u.userId" class="user-item">
            <UserAvatar :src="u.avatar" :name="u.nickname" :seed="u.userId" :size="40" />
            <div class="flex-1">
              <div class="user-name">{{ u.nickname }}</div>
              <div class="user-account">{{ u.account }}</div>
            </div>
            <el-button
              v-if="u.relationStatus === 'NONE'"
              type="primary"
              :icon="Plus"
              size="small"
              @click="onSendRequest(u)"
            >
              加好友
            </el-button>
            <el-tag v-else-if="u.relationStatus === 'FRIEND'" type="success">已是好友</el-tag>
            <el-tag v-else-if="u.relationStatus === 'PENDING_SENT'" type="warning">待处理</el-tag>
            <el-tag v-else type="info">待您处理</el-tag>
          </div>
          <el-empty v-if="searchResults.length === 0" description="搜索用户" />
        </div>
      </el-tab-pane>

      <el-tab-pane name="requests">
        <template #label>
          好友申请
          <el-badge v-if="friendStore.pendingCount > 0" :value="friendStore.pendingCount" />
        </template>
        <div class="request-list">
          <div v-for="r in friendStore.pendingRequests" :key="r.id" class="request-item">
            <UserAvatar :src="r.fromAvatar" :name="r.fromNickname" :seed="r.fromUserId" :size="40" />
            <div class="flex-1">
              <div class="req-name">{{ r.fromNickname }}（{{ r.fromAccount }}）</div>
              <div class="req-msg">{{ r.verifyMessage || '请求添加您为好友' }}</div>
            </div>
            <el-button type="primary" size="small" @click="onHandle(r.id, 'ACCEPT')">同意</el-button>
            <el-button size="small" @click="onHandle(r.id, 'REJECT')">拒绝</el-button>
          </div>
          <el-empty v-if="friendStore.pendingRequests.length === 0" description="暂无待处理申请" />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped lang="scss">
.friends-page {
  height: 100%;
  background: var(--bg-canvas);
  padding: var(--space-4) var(--space-6);
  overflow-y: auto;
}
.toolbar {
  margin-bottom: var(--space-4);
}
.group-title {
  display: flex;
  justify-content: space-between;
  align-items: center;
  width: 100%;
  padding-right: var(--space-4);
}
.friend-item,
.user-item,
.request-item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-2);
  border-bottom: var(--border-width) solid var(--border-color-light);
  background: var(--bg-surface);
  backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  box-shadow: var(--shadow-xs);
}
.friend-item.clickable {
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }
}
.friend-name,
.user-name,
.req-name {
  font-weight: 500;
}
.friend-account,
.user-account,
.req-msg {
  font-size: 12px;
  color: var(--text-secondary);
}
.friend-nick {
  font-size: 12px;
  color: var(--text-tertiary);
  font-weight: 400;
}
.search-bar {
  display: flex;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}
</style>