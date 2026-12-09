<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { Plus, Setting } from '@element-plus/icons-vue';
import { useGroupStore } from '@/store/group';
import { useFriendStore } from '@/store/friend';
import { useUserStore } from '@/store/user';
import { useChatStore } from '@/store/chat';
import { useRouter } from 'vue-router';
import { showDangerConfirm } from '@/utils/dialog';
import UserAvatar from '@/components/global/UserAvatar.vue';
import GroupSettingsDrawer from '@/components/chat/GroupSettingsDrawer.vue';
import type { GroupSummary } from '@/api/group';
import type { LocalConversation } from '@shared/types';

const groupStore = useGroupStore();
const friendStore = useFriendStore();
const userStore = useUserStore();
const chatStore = useChatStore();
const router = useRouter();

const createDialogVisible = ref(false);
const createForm = ref({ name: '', memberIds: [] as number[] });
const creating = ref(false);

const detailDrawerVisible = ref(false);
const inviteDialogVisible = ref(false);
const inviteIds = ref<number[]>([]);

const allFriends = computed(() => friendStore.allFriends);
const currentGroup = computed(() =>
  groupStore.groups.find((g) => g.id === groupStore.currentGroupId),
);
/** 群主身份：以服务端 ownerId 与当前用户比对 */
const isOwner = computed(() =>
  currentGroup.value ? currentGroup.value.ownerId === userStore.userId : false,
);
/** 当前群是否已解散 */
const isDissolved = computed(() => currentGroup.value?.groupStatus === 2);

onMounted(async () => {
  await friendStore.refresh();
  // 群列表数据源：后端「我加入的群」接口（被邀请入群的成员同样可见）
  let listLoaded = false;
  try {
    await groupStore.refreshMyGroups();
    listLoaded = true;
  } catch (e: unknown) {
    // 错误已由 http 拦截器提示
  }
  // 本地会话用于展示最近消息，并按服务端群状态同步会话状态
  await chatStore.loadConversations();
  await syncConversationStatuses(listLoaded);
});

/** 群会话 id 约定：group_<群id>（与后端广播、chat store 的 receiveMessage 一致） */
function groupConversationId(groupId: number): string {
  return `group_${groupId}`;
}

/** 是否为群主（列表项标记） */
function isGroupOwner(group: GroupSummary): boolean {
  return group.ownerId === userStore.userId;
}

/** 群列表项的最近消息（来自本地会话表） */
function lastMessageOf(groupId: number): string {
  const conv = chatStore.conversations.find(
    (c) => c.conversationId === groupConversationId(groupId),
  );
  return conv?.lastMsgContent ?? '';
}

/** 写入本地会话状态（IPC 需传普通对象，不能传响应式代理） */
async function writeConversationStatus(
  conv: LocalConversation,
  status: LocalConversation['status'],
): Promise<void> {
  if (conv.status === status) return;
  conv.status = status;
  await window.wechat.db.upsertConversation({ ...conv });
}

/**
 * 依据服务端群信息同步本地会话（名称 / 头像 / 状态）
 * 已解散 → DISSOLVED（聊天页展示「已解散」且禁止发送）；正常 → ACTIVE（重新入群后恢复可聊）
 */
async function syncConversation(conv: LocalConversation, group: GroupSummary): Promise<void> {
  const status: LocalConversation['status'] = group.groupStatus === 2 ? 'DISSOLVED' : 'ACTIVE';
  const nameChanged = conv.targetName !== group.name;
  const avatarChanged = group.avatar !== undefined && conv.targetAvatar !== group.avatar;
  if (!nameChanged && !avatarChanged && conv.status === status) return;
  conv.targetName = group.name;
  if (group.avatar !== undefined) conv.targetAvatar = group.avatar;
  conv.status = status;
  await window.wechat.db.upsertConversation({ ...conv });
}

/**
 * 依据服务端群状态同步本地群会话
 * - 在列表中的群：已解散 → DISSOLVED，正常 → ACTIVE（重新入群后恢复可聊）
 * - 不在列表中的群（已退群/被移出/群主解散）：本地会话标记为 EXITED
 * @param listLoaded 群列表是否加载成功（加载失败时不做「不在列表」的判定，避免误标）
 */
async function syncConversationStatuses(listLoaded: boolean): Promise<void> {
  let changed = false;
  for (const g of groupStore.groups) {
    const conv = chatStore.conversations.find(
      (c) => c.conversationId === groupConversationId(g.id),
    );
    if (!conv) continue;
    const before = `${conv.targetName}|${conv.targetAvatar}|${conv.status}`;
    await syncConversation(conv, g);
    if (before !== `${conv.targetName}|${conv.targetAvatar}|${conv.status}`) changed = true;
  }
  if (listLoaded) {
    for (const conv of chatStore.conversations) {
      if (conv.conversationType !== 'GROUP' || conv.status !== 'ACTIVE') continue;
      const inGroup = groupStore.groups.some((g) => g.id === conv.targetId);
      if (inGroup) continue;
      await writeConversationStatus(conv, 'EXITED');
      changed = true;
    }
  }
  if (changed) await chatStore.loadConversations();
}

/** 打开群会话（跳转到聊天页） */
async function openGroupChat(group: GroupSummary): Promise<void> {
  const conversationId = groupConversationId(group.id);
  // 确保本地会话表中存在该会话（会话列表完全来自本地 SQLite）
  const conv = await chatStore.ensureConversation({
    conversationId,
    conversationType: 'GROUP',
    targetId: group.id,
    targetName: group.name,
    targetAvatar: group.avatar,
  });
  // 同步本地会话：群已解散 → DISSOLVED（聊天页展示「已解散」且禁止发送）
  await syncConversation(conv, group);
  await chatStore.loadConversations();
  await chatStore.openConversation(conversationId);
  void router.push({ name: 'Chat' });
}

/** 打开创建群聊对话框 */
function openCreateDialog(): void {
  if (allFriends.value.length < 2) {
    ElMessage.warning('至少需要 2 名好友才能创建群聊');
    return;
  }
  createForm.value = { name: '', memberIds: [] };
  createDialogVisible.value = true;
}

/** 提交创建 */
async function onSubmitCreate(): Promise<void> {
  const name = createForm.value.name.trim();
  if (!name || name.length > 30) {
    ElMessage.warning('群名称需为 1~30 个字符');
    return;
  }
  if (createForm.value.memberIds.length < 2) {
    ElMessage.warning('至少选择 2 名好友');
    return;
  }
  creating.value = true;
  try {
    const groupId = await groupStore.create(name, createForm.value.memberIds);
    createDialogVisible.value = false;
    // 创建成功后打开群会话
    const created = groupStore.groups.find((g) => g.id === groupId);
    await openGroupChat(
      created ?? {
        id: groupId,
        name,
        ownerId: userStore.userId,
        groupStatus: 1,
        memberCount: createForm.value.memberIds.length + 1,
      },
    );
  } catch (e: unknown) {
    // 错误已由 http 拦截器提示
  } finally {
    creating.value = false;
  }
}

/** 查看群详情 */
async function viewDetail(group: GroupSummary): Promise<void> {
  try {
    await groupStore.loadMembers(group.id);
    detailDrawerVisible.value = true;
  } catch (e: unknown) {
    // 错误已由 http 拦截器提示（如已退群/已解散无法查看成员）
  }
}

/** 群设置保存后刷新群列表与会话状态 */
async function onGroupSettingsUpdated(): Promise<void> {
  try {
    await groupStore.refreshMyGroups();
  } catch {
    // 刷新失败保留旧数据
  }
  await chatStore.loadConversations();
}

/** 群内对成员发消息（含已开启直聊的非好友） */
async function onOpenPrivateFromGroup(payload: {
  userId: number;
  name: string;
  avatar?: string;
}): Promise<void> {
  try {
    await chatStore.openPrivateChat({
      userId: payload.userId,
      nickname: payload.name,
      avatar: payload.avatar,
    });
    detailDrawerVisible.value = false;
    await router.push({ name: 'Chat' });
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '发起会话失败');
  }
}

/** 邀请成员 */
function openInviteDialog(): void {
  if (isDissolved.value) {
    ElMessage.warning('群聊已解散，无法邀请成员');
    return;
  }
  inviteIds.value = [];
  inviteDialogVisible.value = true;
}

async function onSubmitInvite(): Promise<void> {
  if (!currentGroup.value) return;
  if (inviteIds.value.length === 0) {
    ElMessage.warning('请选择要邀请的好友');
    return;
  }
  try {
    await groupStore.invite(currentGroup.value.id, inviteIds.value);
    inviteDialogVisible.value = false;
  } catch (e: unknown) {
    // 错误已由 http 拦截器提示
  }
}

/** 退群 */
async function onExit(group: GroupSummary): Promise<void> {
  const ok = await showDangerConfirm(
    '退出群聊',
    `确定退出群聊 "${group.name}" 吗？退出后不再接收新消息，历史记录仍保留本地。`,
  );
  if (!ok) return;
  try {
    await groupStore.exit(group.id);
    detailDrawerVisible.value = false;
    // 本地会话标记为 EXITED
    const conv = chatStore.conversations.find(
      (c) => c.conversationId === groupConversationId(group.id),
    );
    if (conv) {
      await writeConversationStatus(conv, 'EXITED');
      await chatStore.loadConversations();
    }
  } catch (e: unknown) {
    // 错误已提示
  }
}

/** 解散群 */
async function onDismiss(group: GroupSummary): Promise<void> {
  const ok = await showDangerConfirm(
    '解散群聊',
    `确定解散群聊 "${group.name}" 吗？解散后所有成员将被移出，操作不可恢复。`,
  );
  if (!ok) return;
  try {
    await groupStore.dismiss(group.id);
    detailDrawerVisible.value = false;
    const conv = chatStore.conversations.find(
      (c) => c.conversationId === groupConversationId(group.id),
    );
    if (conv) {
      await writeConversationStatus(conv, 'DISSOLVED');
      await chatStore.loadConversations();
    }
  } catch (e: unknown) {
    // 错误已提示
  }
}

/** 可邀请的好友（排除已在群的） */
const invitableFriends = computed(() => {
  const memberIds = new Set(groupStore.currentMembers.map((m) => m.userId));
  return allFriends.value.filter((f) => !memberIds.has(f.userId));
});
</script>

<template>
  <div class="groups-page">
    <div class="toolbar">
      <el-button type="primary" :icon="Plus" @click="openCreateDialog">创建群聊</el-button>
      <span class="hint">选择 2 名以上好友即可创建群聊</span>
    </div>

    <!-- 群列表（数据源：后端「我加入的群」接口） -->
    <div class="group-list" v-loading="groupStore.loading">
      <div
        v-for="g in groupStore.groups"
        :key="g.id"
        class="group-item"
        @click="openGroupChat(g)"
      >
        <UserAvatar
          :src="g.avatar"
          :name="g.name"
          :seed="`group_${g.id}`"
          :size="48"
          shape="square"
        />
        <div class="flex-1">
          <div class="group-name">
            <span class="ellipsis">{{ g.name }}</span>
            <el-tag v-if="isGroupOwner(g)" type="warning" size="small">群主</el-tag>
            <el-tag v-if="g.groupStatus === 2" type="info" size="small">已解散</el-tag>
          </div>
          <div class="group-meta ellipsis">
            {{ g.memberCount }} 位成员
            <span v-if="lastMessageOf(g.id)"> · {{ lastMessageOf(g.id) }}</span>
          </div>
        </div>
        <el-button :icon="Setting" circle text @click.stop="viewDetail(g)" />
      </div>
      <el-empty
        v-if="!groupStore.loading && groupStore.groups.length === 0"
        description="暂无群聊，点击上方按钮创建"
      />
    </div>

    <!-- 创建群聊对话框 -->
    <el-dialog
      v-model="createDialogVisible"
      title="创建群聊"
      width="500"
      append-to-body
    >
      <el-form label-width="80px">
        <el-form-item label="群名称" required>
          <el-input
            v-model="createForm.name"
            placeholder="请输入群名称（≤30字）"
            maxlength="30"
            show-word-limit
          />
        </el-form-item>
        <el-form-item label="选择成员" required>
          <el-select
            v-model="createForm.memberIds"
            multiple
            placeholder="至少选择 2 名好友"
            style="width: 100%"
          >
            <el-option
              v-for="f in allFriends"
              :key="f.userId"
              :label="f.nickname"
              :value="f.userId"
            />
          </el-select>
          <div class="hint">已选 {{ createForm.memberIds.length }} 人</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="onSubmitCreate">创建</el-button>
      </template>
    </el-dialog>

    <!-- 群设置抽屉：群公告 / 管理员 / 群成员 / 非好友直聊 / 退群·解散 -->
    <GroupSettingsDrawer
      v-model:visible="detailDrawerVisible"
      :group-id="currentGroup?.id ?? null"
      @updated="onGroupSettingsUpdated"
      @open-private="onOpenPrivateFromGroup"
    />

    <!-- 邀请成员对话框 -->
    <el-dialog
      v-model="inviteDialogVisible"
      title="邀请好友"
      width="400"
      append-to-body
    >
      <el-select
        v-model="inviteIds"
        multiple
        placeholder="选择要邀请的好友"
        style="width: 100%"
      >
        <el-option
          v-for="f in invitableFriends"
          :key="f.userId"
          :label="f.nickname"
          :value="f.userId"
        />
      </el-select>
      <el-empty v-if="invitableFriends.length === 0" description="暂无可邀请的好友" />
      <template #footer>
        <el-button @click="inviteDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="onSubmitInvite">邀请</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.groups-page {
  height: 100%;
  background: var(--bg-canvas);
  padding: var(--space-4) var(--space-6);
  overflow-y: auto;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
  .hint {
    color: var(--text-secondary);
    font-size: 13px;
  }
}
.group-list {
  .group-item {
    display: flex;
    align-items: center;
    gap: var(--space-3);
    padding: var(--space-3);
    border-radius: var(--radius-md);
    cursor: pointer;
    margin-bottom: var(--space-2);
    background: var(--bg-surface);
    backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
    box-shadow: var(--shadow-sm);
    transition: background-color var(--duration-fast) var(--ease-standard);

    &:hover {
      background: var(--bg-hover);
    }
    .group-name {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      font-weight: 500;
      margin-bottom: var(--space-1);

      .ellipsis {
        min-width: 0;
      }
    }
    .group-meta {
      font-size: 12px;
      color: var(--text-secondary);
    }
  }
}
.group-detail {
  .info-row {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: var(--space-2) 0;
    .label {
      color: var(--text-secondary);
    }
  }
  .section-title {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: var(--space-3);
    font-weight: 500;
  }
  .member-list {
    max-height: 400px;
    overflow-y: auto;

    .member-item {
      display: flex;
      align-items: center;
      gap: var(--space-3);
      padding: var(--space-2) 0;

      .member-time {
        font-size: 12px;
        color: var(--text-secondary);
      }
    }
  }
  .danger-zone {
    margin-top: var(--space-4);

    .dissolved-tip {
      font-size: 13px;
      color: var(--text-secondary);
    }
  }
}
.hint {
  font-size: 12px;
  color: var(--text-secondary);
  margin-top: var(--space-1);
}
</style>
