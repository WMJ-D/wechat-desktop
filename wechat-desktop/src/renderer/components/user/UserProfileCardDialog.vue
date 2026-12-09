<script setup lang="ts">
/**
 * 用户资料卡：聊天里点击头像/昵称先展示基本资料，
 * 再由「动态」进入独立用户动态页（对应微信的资料浮层）。
 */
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import type { InputInstance } from 'element-plus';
import { ChatDotRound, EditPen, Message, Picture } from '@element-plus/icons-vue';
import { getUserCard, type UserCard } from '@/api/user';
import { downloadMedia } from '@/api/media';
import { useFriendStore } from '@/store/friend';
import UserAvatar from '@/components/global/UserAvatar.vue';

const props = defineProps<{
  visible: boolean;
  userId: number | null;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'open-moments', userId: number, card: UserCard): void;
  (e: 'send-message', userId: number, card: UserCard): void;
}>();

const loading = ref(false);
const card = ref<UserCard | null>(null);
/** 动态缩略图需要带鉴权下载，转成 blob URL 展示 */
const thumbUrls = ref<string[]>([]);

const friendStore = useFriendStore();
const remarkInputRef = ref<InputInstance>();
const editingRemark = ref(false);
const remarkDraft = ref('');
const savingRemark = ref(false);

const canEditRemark = computed(() => !!card.value?.friend && !card.value?.self);

/** 点击姓名或备注行进入备注编辑 */
function startEditRemark(): void {
  if (!canEditRemark.value || editingRemark.value || savingRemark.value) return;
  editingRemark.value = true;
  remarkDraft.value = card.value?.remark ?? '';
  void nextTick(() => remarkInputRef.value?.focus());
}

function cancelEditRemark(): void {
  if (savingRemark.value) return;
  editingRemark.value = false;
  remarkDraft.value = '';
}

async function saveRemark(): Promise<void> {
  if (!card.value || !canEditRemark.value || savingRemark.value) return;
  const value = remarkDraft.value.trim();
  if (value.length > 64) {
    ElMessage.warning('备注最多 64 个字符');
    return;
  }
  savingRemark.value = true;
  try {
    await friendStore.setRemark(card.value.userId, value);
    card.value.remark = value || undefined;
    editingRemark.value = false;
    ElMessage.success(value ? '备注已更新' : '备注已清除');
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '修改备注失败');
  } finally {
    savingRemark.value = false;
  }
}

function releaseThumbs(): void {
  thumbUrls.value.forEach((u) => URL.revokeObjectURL(u));
  thumbUrls.value = [];
}

onBeforeUnmount(releaseThumbs);

watch(
  () => [props.visible, props.userId] as const,
  async ([visible, userId]) => {
    if (!visible || !userId) return;
    loading.value = true;
    card.value = null;
    editingRemark.value = false;
    remarkDraft.value = '';
    releaseThumbs();
    try {
      card.value = await getUserCard(userId);
      const urls = await Promise.all(
        (card.value.momentThumbs ?? []).map(async (thumb) => {
          // /api/v1/media/{fileUuid}/download
          const match = /\/media\/([^/]+)\/download/.exec(thumb);
          if (!match) return '';
          try {
            const blob = await downloadMedia(match[1]);
            return URL.createObjectURL(blob);
          } catch {
            return '';
          }
        }),
      );
      thumbUrls.value = urls.filter(Boolean);
    } catch (e: unknown) {
      ElMessage.error(e instanceof Error ? e.message : '加载用户资料失败');
    } finally {
      loading.value = false;
    }
  },
  { immediate: true },
);

const displayName = computed(() => card.value?.remark || card.value?.nickname || '');
const thumbs = computed(() => thumbUrls.value);

function close(): void {
  emit('update:visible', false);
}

function openMoments(): void {
  if (!card.value) return;
  emit('open-moments', card.value.userId, card.value);
  close();
}

function sendMessage(): void {
  if (!card.value) return;
  emit('send-message', card.value.userId, card.value);
  close();
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    width="360px"
    :show-close="false"
    align-center
    append-to-body
    class="profile-card-dialog"
    @update:model-value="emit('update:visible', $event)"
  >
    <div v-loading="loading" class="profile-card">
      <button class="close-btn" type="button" aria-label="关闭" @click="close">×</button>

      <div class="hero">
        <UserAvatar
          :src="card?.avatar ?? undefined"
          :name="card?.nickname"
          :seed="card?.userId"
          :size="64"
        />
        <div class="hero-main">
          <div class="name-row">
            <template v-if="editingRemark">
              <el-input
                ref="remarkInputRef"
                v-model="remarkDraft"
                class="remark-input"
                size="small"
                maxlength="64"
                placeholder="输入备注，留空则清除"
                @click.stop
                @keydown.enter.prevent="saveRemark"
                @keydown.esc.prevent="cancelEditRemark"
              />
              <el-button
                size="small"
                type="primary"
                :loading="savingRemark"
                @click.stop="saveRemark"
              >
                保存
              </el-button>
              <button
                v-if="!savingRemark"
                type="button"
                class="remark-cancel"
                @click.stop="cancelEditRemark"
              >
                取消
              </button>
            </template>
            <template v-else>
              <span
                class="name"
                :class="{ editable: canEditRemark }"
                :title="canEditRemark ? '点击修改备注' : undefined"
                @click.stop="startEditRemark"
              >
                {{ displayName || '加载中…' }}
              </span>
              <el-icon v-if="canEditRemark" class="name-edit-icon" :size="13">
                <EditPen />
              </el-icon>
              <span v-if="card?.friend" class="badge">好友</span>
              <span v-if="card?.self" class="badge self">我</span>
            </template>
          </div>
          <div v-if="card?.remark && card.remark !== card.nickname" class="sub">
            昵称：{{ card.nickname }}
          </div>
          <div class="sub">微信号：{{ card?.account || '—' }}</div>
        </div>
      </div>

      <div v-if="card" class="meta">
        <div
          class="meta-row remark-row"
          :class="{ editable: canEditRemark }"
          :title="canEditRemark ? '点击修改备注' : undefined"
          @click="startEditRemark"
        >
          <span class="label">备注</span>
          <span class="value">{{ card.remark || '未设置' }}</span>
          <span v-if="canEditRemark" class="remark-edit-btn">
            <el-icon :size="12"><EditPen /></el-icon>
            修改
          </span>
        </div>
        <div class="meta-row">
          <span class="label">手机号</span>
          <span class="value">{{ card.phone || '未公开' }}</span>
        </div>
        <div class="meta-row">
          <span class="label">共同群聊</span>
          <span class="value">
            {{ card.commonGroupCount ? `${card.commonGroupCount} 个` : '暂无' }}
          </span>
        </div>
        <div v-if="card.commonGroups.length" class="group-tags">
          <span v-for="g in card.commonGroups.slice(0, 4)" :key="g" class="group-tag">{{ g }}</span>
        </div>
      </div>

      <button v-if="card" type="button" class="moment-entry" @click="openMoments">
        <div class="moment-head">
          <span class="moment-title">
            <el-icon><Picture /></el-icon>
            动态
            <span v-if="card.momentCount" class="moment-count">{{ card.momentCount }}</span>
          </span>
          <span class="moment-more">查看全部 ›</span>
        </div>
        <div v-if="thumbs.length" class="moment-thumbs">
          <img v-for="(t, i) in thumbs" :key="i" :src="t" alt="动态图片" />
        </div>
        <div v-else class="moment-empty">
          {{ card.momentCount ? '点击查看全部动态' : '暂无对其可见的动态' }}
        </div>
      </button>

      <div class="actions">
        <el-button :icon="Message" :disabled="!card || card.self" @click="sendMessage">
          发消息
        </el-button>
        <el-button type="primary" :icon="ChatDotRound" :disabled="!card" @click="openMoments">
          动态
        </el-button>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.profile-card {
  position: relative;
  padding: 8px 4px 2px;
  color: var(--text-primary);
}

.close-btn {
  position: absolute;
  top: -4px;
  right: 0;
  width: 28px;
  height: 28px;
  border: none;
  border-radius: 50%;
  background: var(--bg-page);
  color: var(--text-secondary);
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
  box-shadow: var(--shadow-raised-sm, none);

  &:hover { color: var(--text-primary); }
}

.hero {
  display: flex;
  gap: 14px;
  align-items: center;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--border-subtle, rgba(0, 0, 0, 0.06));
}

.hero-main { min-width: 0; flex: 1; }

.name-row { display: flex; align-items: center; gap: 8px; }

.name {
  font-size: 18px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;

  &.editable {
    padding: 1px 4px;
    margin-left: -4px;
    border-radius: 6px;
    cursor: pointer;

    &:hover {
      background: var(--bg-hover);
    }
  }
}

.name-edit-icon {
  flex-shrink: 0;
  color: var(--accent-primary);
  opacity: 0.75;
}

.remark-input {
  width: 132px;
  flex: none;

  :deep(.el-input__wrapper) {
    padding: 1px 8px;
  }
}

.remark-cancel {
  flex-shrink: 0;
  padding: 0;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;

  &:hover {
    color: var(--text-primary);
  }
}

.badge {
  flex-shrink: 0;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  color: var(--color-primary, #6b7cff);
  background: color-mix(in srgb, var(--color-primary, #6b7cff) 12%, transparent);

  &.self { color: #12a06c; background: rgba(18, 160, 108, 0.12); }
}

.sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.meta { padding: 14px 0 10px; }

.meta-row {
  display: flex;
  gap: 12px;
  padding: 5px 0;
  font-size: 13px;

  &.remark-row {
    margin: 0 -6px;
    padding: 5px 6px;
    border-radius: 6px;

    &.editable {
      cursor: pointer;

      &:hover {
        background: var(--bg-hover);
      }
    }
  }
}

.remark-edit-btn {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-left: auto;
  flex-shrink: 0;
  font-size: 12px;
  color: var(--accent-primary);
}

.label { width: 62px; flex-shrink: 0; color: var(--text-secondary); }
.value { color: var(--text-primary); word-break: break-all; }

.group-tags { display: flex; flex-wrap: wrap; gap: 6px; padding: 4px 0 0 74px; }

.group-tag {
  max-width: 100%;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11px;
  color: var(--text-secondary);
  background: var(--bg-page);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.moment-entry {
  display: block;
  width: 100%;
  padding: 12px;
  border: none;
  border-radius: 12px;
  text-align: left;
  cursor: pointer;
  color: var(--text-primary);
  background: var(--bg-page);
  box-shadow: var(--shadow-inset-sm, inset 0 0 0 1px rgba(0, 0, 0, 0.04));

  &:hover { filter: brightness(0.99); }
}

.moment-head { display: flex; align-items: center; justify-content: space-between; }

.moment-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
}

.moment-count { color: var(--text-secondary); font-weight: 400; }
.moment-more { font-size: 12px; color: var(--text-secondary); }

.moment-thumbs {
  display: flex;
  gap: 6px;
  margin-top: 10px;

  img {
    width: 68px;
    height: 68px;
    object-fit: cover;
    border-radius: 8px;
    background: var(--bg-disabled);
  }
}

.moment-empty { margin-top: 8px; font-size: 12px; color: var(--text-secondary); }

.actions {
  display: flex;
  gap: 10px;
  padding-top: 16px;

  .el-button { flex: 1; margin-left: 0; }
}
</style>
