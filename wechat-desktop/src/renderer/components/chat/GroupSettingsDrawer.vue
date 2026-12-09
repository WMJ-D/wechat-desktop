<script setup lang="ts">
/**
 * 群设置抽屉
 *
 * 对齐微信「群聊信息」：群聊名称 / 群公告 / 我在本群的昵称 / 群成员 / 管理员 /
 * 非好友成员直接聊天开关 / 添加成员 / 退群 / 解散群。
 */
import { computed, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { Plus, Delete } from '@element-plus/icons-vue';
import {
  addGroupMembers, dismissGroup, exitGroup, groupSettings, removeGroupMember,
  setGroupAdmin, updateGroupSettings, type GroupMemberInfo, type GroupSettings,
} from '@/api/group';
import { useFriendStore } from '@/store/friend';
import { useGroupStore } from '@/store/group';
import { useUserStore } from '@/store/user';
import { showDangerConfirm } from '@/utils/dialog';
import UserAvatar from '@/components/global/UserAvatar.vue';

const props = defineProps<{
  visible: boolean;
  groupId: number | null;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'updated'): void;
  (e: 'open-private', payload: { userId: number; name: string; avatar?: string }): void;
}>();

const friendStore = useFriendStore();
const groupStore = useGroupStore();
const userStore = useUserStore();

const loading = ref(false);
const settings = ref<GroupSettings | null>(null);
const saving = ref(false);

/** 可编辑副本 */
const nameDraft = ref('');
const noticeDraft = ref('');
const nicknameDraft = ref('');
const allowNonFriendChat = ref<0 | 1>(0);

/** 添加成员弹窗 */
const addVisible = ref(false);
const manualUserId = ref('');
const pickedUserIds = ref<number[]>([]);

const isOwner = computed(() => settings.value?.myRole === 0);
const isManager = computed(() => {
  const role = settings.value?.myRole;
  return role === 0 || role === 2;
});

const memberIds = computed(() => new Set((settings.value?.members ?? []).map((m) => m.userId)));

/** 可以添加的候选：好友中尚未入群的人 */
const addableFriends = computed(() =>
  friendStore.allFriends
    .filter((f) => !memberIds.value.has(f.userId) && f.userId !== userStore.userId)
    .map((f) => ({ userId: f.userId, name: f.remark || f.nickname, avatar: f.avatar })),
);

watch(
  () => [props.visible, props.groupId] as const,
  ([visible, groupId]) => {
    if (visible && groupId) void load(groupId);
  },
  { immediate: true },
);

async function load(groupId: number): Promise<void> {
  loading.value = true;
  try {
    if (friendStore.allFriends.length === 0) await friendStore.refresh();
    const data = await groupSettings(groupId);
    settings.value = data;
    nameDraft.value = data.name;
    noticeDraft.value = data.notice ?? '';
    nicknameDraft.value = data.myGroupNickname ?? '';
    allowNonFriendChat.value = data.allowNonFriendChat;
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '加载群设置失败');
  } finally {
    loading.value = false;
  }
}

function close(): void {
  emit('update:visible', false);
}

/** 保存基本信息 */
async function onSaveBasic(): Promise<void> {
  if (!settings.value) return;
  saving.value = true;
  try {
    await updateGroupSettings(settings.value.groupId, {
      ...(isManager.value ? { name: nameDraft.value.trim(), notice: noticeDraft.value } : {}),
      myGroupNickname: nicknameDraft.value.trim(),
    });
    ElMessage.success('已保存');
    await load(settings.value.groupId);
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '保存失败');
  } finally {
    saving.value = false;
  }
}

/** 非好友成员直聊开关 */
async function onToggleNonFriendChat(value: boolean): Promise<void> {
  if (!settings.value) return;
  const next = value ? 1 : 0;
  try {
    await updateGroupSettings(settings.value.groupId, { allowNonFriendChat: next });
    allowNonFriendChat.value = next;
    ElMessage.success(next ? '已开启非好友成员直接聊天' : '已关闭非好友成员直接聊天');
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '设置失败');
  }
}

/** 设置 / 取消管理员 */
async function onToggleAdmin(member: GroupMemberInfo): Promise<void> {
  if (!settings.value) return;
  const makeAdmin = member.memberRole !== 2;
  try {
    await setGroupAdmin(settings.value.groupId, member.userId, makeAdmin);
    ElMessage.success(makeAdmin ? '已设为管理员' : '已取消管理员');
    await load(settings.value.groupId);
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '操作失败');
  }
}

/** 移除成员 */
async function onRemoveMember(member: GroupMemberInfo): Promise<void> {
  if (!settings.value) return;
  const name = displayNameOf(member);
  const ok = await showDangerConfirm('移除成员', `确定将「${name}」移出该群吗？`);
  if (!ok) return;
  try {
    await removeGroupMember(settings.value.groupId, member.userId);
    ElMessage.success('已移除');
    await load(settings.value.groupId);
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '移除失败');
  }
}

/** 添加成员（好友 + 手动输入非好友ID） */
async function onAddMembers(): Promise<void> {
  if (!settings.value) return;
  const manual = manualUserId.value
    .split(/[\s,，、]+/)
    .map((s) => Number(s.trim()))
    .filter((n) => Number.isInteger(n) && n > 0);
  const ids = [...new Set([...pickedUserIds.value, ...manual])];
  if (ids.length === 0) {
    ElMessage.warning('请选择好友或输入用户ID');
    return;
  }
  try {
    await addGroupMembers(settings.value.groupId, ids);
    ElMessage.success('已添加');
    addVisible.value = false;
    pickedUserIds.value = [];
    manualUserId.value = '';
    await load(settings.value.groupId);
    await groupStore.safeRefreshMyGroups();
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '添加失败');
  }
}

async function onExit(): Promise<void> {
  if (!settings.value) return;
  const ok = await showDangerConfirm('退出群聊', '退出后将不再接收该群消息，确定退出吗？');
  if (!ok) return;
  try {
    await exitGroup(settings.value.groupId);
    ElMessage.success('已退出群聊');
    close();
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '退出失败');
  }
}

async function onDismiss(): Promise<void> {
  if (!settings.value) return;
  const ok = await showDangerConfirm('解散群聊', '解散后所有成员都将无法继续发言，确定解散吗？');
  if (!ok) return;
  try {
    await dismissGroup(settings.value.groupId);
    ElMessage.success('群聊已解散');
    close();
    emit('updated');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '解散失败');
  }
}

/** 成员展示名：群昵称 > 备注 > 昵称 */
function displayNameOf(m: GroupMemberInfo): string {
  if (m.userId === userStore.userId) return m.groupNickname || userStore.nickname;
  return m.groupNickname || m.remark || friendStore.findFriend(m.userId)?.remark
    || m.nickname || `用户 ${m.userId}`;
}

function roleLabel(m: GroupMemberInfo): string {
  if (m.memberRole === 0) return '群主';
  if (m.memberRole === 2) return '管理员';
  return '';
}

/** 非好友成员可以私聊（开关开启时） */
function canChat(m: GroupMemberInfo): boolean {
  if (m.userId === userStore.userId) return false;
  return !!m.friend || allowNonFriendChat.value === 1;
}

function onChat(member: GroupMemberInfo): void {
  emit('open-private', {
    userId: member.userId,
    name: displayNameOf(member),
    avatar: member.avatar,
  });
}

function togglePick(userId: number): void {
  const idx = pickedUserIds.value.indexOf(userId);
  if (idx >= 0) pickedUserIds.value.splice(idx, 1);
  else pickedUserIds.value.push(userId);
}
</script>

<template>
  <el-drawer
    :model-value="visible"
    title="群聊设置"
    size="380px"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <div v-loading="loading" class="group-settings">
      <template v-if="settings">
        <!-- 基本信息 -->
        <section class="section">
          <div class="field">
            <label>群聊名称</label>
            <el-input
              v-model="nameDraft"
              :disabled="!isManager"
              maxlength="30"
              show-word-limit
            />
            <p v-if="!isManager" class="hint">仅群主或管理员可修改</p>
          </div>

          <div class="field">
            <label>群公告</label>
            <el-input
              v-model="noticeDraft"
              type="textarea"
              :rows="3"
              :disabled="!isManager"
              maxlength="500"
              show-word-limit
              :placeholder="isManager ? '群主未设置' : '群主未设置'"
            />
            <p v-if="!isManager" class="hint">仅群主或管理员可修改</p>
          </div>

          <div class="field">
            <label>我在本群的昵称</label>
            <el-input
              v-model="nicknameDraft"
              maxlength="32"
              placeholder="仅群内展示"
              show-word-limit
            />
          </div>

          <el-button type="primary" :loading="saving" @click="onSaveBasic">保存</el-button>
        </section>

        <!-- 非好友成员直聊 -->
        <section class="section switch-section">
          <div class="switch-text">
            <div class="switch-title">允许群内非好友成员直接聊天</div>
            <div class="hint">开启后，本群成员之间即使不是好友也能发起私聊</div>
          </div>
          <el-switch
            :model-value="allowNonFriendChat === 1"
            :disabled="!isManager"
            @update:model-value="onToggleNonFriendChat(!!$event)"
          />
        </section>

        <!-- 成员列表 -->
        <section class="section">
          <div class="section-head">
            <span>群成员（{{ settings.memberCount }}）</span>
            <el-button
              v-if="isManager"
              size="small"
              :icon="Plus"
              text
              type="primary"
              @click="addVisible = true"
            >
              添加成员
            </el-button>
          </div>
          <div class="member-list">
            <div v-for="m in settings.members" :key="m.userId" class="member-item">
              <UserAvatar :src="m.avatar" :name="displayNameOf(m)" :seed="m.userId" :size="34" />
              <div class="member-main">
                <div class="member-name">
                  {{ displayNameOf(m) }}
                  <span v-if="roleLabel(m)" class="role-tag">{{ roleLabel(m) }}</span>
                  <span v-if="!m.friend && m.userId !== userStore.userId" class="nonfriend-tag">
                    非好友
                  </span>
                </div>
                <div class="member-sub">
                  {{ m.groupNickname && m.groupNickname !== m.nickname ? `昵称：${m.nickname}` : '' }}
                </div>
              </div>
              <div class="member-actions">
                <el-button
                  v-if="canChat(m)"
                  size="small"
                  text
                  type="primary"
                  @click="onChat(m)"
                >
                  发消息
                </el-button>
                <el-button
                  v-if="isOwner && m.memberRole !== 0"
                  size="small"
                  text
                  @click="onToggleAdmin(m)"
                >
                  {{ m.memberRole === 2 ? '取消管理' : '设管理' }}
                </el-button>
                <el-button
                  v-if="isManager && m.memberRole !== 0 && m.userId !== userStore.userId
                    && (isOwner || m.memberRole !== 2)"
                  size="small"
                  text
                  type="danger"
                  :icon="Delete"
                  @click="onRemoveMember(m)"
                />
              </div>
            </div>
          </div>
        </section>

        <!-- 危险操作 -->
        <section class="section danger-section">
          <el-button v-if="!isOwner" type="danger" plain @click="onExit">退出群聊</el-button>
          <el-button v-else type="danger" plain @click="onDismiss">解散群聊</el-button>
        </section>
      </template>
      <el-empty v-else-if="!loading" description="暂无群信息" />
    </div>

    <!-- 添加成员 -->
    <el-dialog v-model="addVisible" title="添加群成员" width="420" append-to-body>
      <div class="add-body">
        <div class="add-subtitle">从好友中选择</div>
        <div class="add-friends">
          <button
            v-for="f in addableFriends"
            :key="f.userId"
            type="button"
            class="add-friend"
            :class="{ picked: pickedUserIds.includes(f.userId) }"
            @click="togglePick(f.userId)"
          >
            <UserAvatar :src="f.avatar" :name="f.name" :seed="f.userId" :size="28" />
            <span class="ellipsis">{{ f.name }}</span>
          </button>
          <div v-if="addableFriends.length === 0" class="hint">好友都已在群内</div>
        </div>
        <div class="add-subtitle">或输入用户ID（支持非好友）</div>
        <el-input
          v-model="manualUserId"
          placeholder="多个ID用空格或逗号分隔"
          clearable
        />
      </div>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" @click="onAddMembers">添加</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<style scoped lang="scss">
.group-settings {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);

  .section {
    padding: var(--space-3);
    border-radius: var(--radius-md);
    background: var(--bg-surface);
    border: var(--border-width) solid var(--border-color-light);

    &.switch-section {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);

      .switch-title {
        font-size: 13px;
        color: var(--text-primary);
      }
    }

    &.danger-section {
      background: transparent;
      border: none;
    }
  }

  .field {
    margin-bottom: var(--space-3);

    label {
      display: block;
      margin-bottom: 6px;
      font-size: 12px;
      color: var(--text-secondary);
    }
  }

  .hint {
    margin: 4px 0 0;
    font-size: 11px;
    color: var(--text-tertiary);
  }

  .section-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-bottom: var(--space-2);
    font-size: 13px;
    font-weight: 500;
  }
}

.member-list {
  max-height: 320px;
  overflow-y: auto;
}

.member-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px 0;
  border-bottom: var(--border-width) solid var(--border-color-light);

  &:last-child {
    border-bottom: none;
  }

  .member-main {
    flex: 1;
    min-width: 0;
  }

  .member-name {
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 13px;
    color: var(--text-primary);
  }

  .role-tag {
    padding: 0 5px;
    border-radius: var(--radius-sm);
    background: var(--accent-primary-soft);
    color: var(--accent-primary);
    font-size: 10px;
  }

  .nonfriend-tag {
    padding: 0 5px;
    border-radius: var(--radius-sm);
    background: var(--bg-disabled);
    color: var(--text-tertiary);
    font-size: 10px;
  }

  .member-sub {
    font-size: 11px;
    color: var(--text-tertiary);
  }

  .member-actions {
    display: flex;
    align-items: center;
    gap: 2px;
  }
}

.add-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.add-subtitle {
  font-size: 12px;
  color: var(--text-secondary);
}

.add-friends {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;

  .add-friend {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    max-width: 150px;
    padding: 4px 8px;
    border: var(--border-width) solid var(--border-color-light);
    border-radius: var(--radius-full);
    background: var(--bg-surface);
    color: var(--text-primary);
    font-size: 12px;
    cursor: pointer;

    &.picked {
      border-color: var(--accent-primary);
      background: var(--accent-primary-soft);
      color: var(--accent-primary);
    }
  }
}
</style>
