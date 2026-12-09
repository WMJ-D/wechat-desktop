<script setup lang="ts">
/**
 * 历史聊天记录窗口
 *
 * 对齐微信「聊天记录」：顶部搜索 + 分类标签（文件 / 图片与视频 / 链接 / 日期 / 群成员），
 * 每条记录右侧提供「定位到聊天位置」。
 */
import { computed, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { Search } from '@element-plus/icons-vue';
import {
  fetchMessageRecords, type MessageHistoryItem, type MessageRecordCategory,
} from '@/api/message';
import type { GroupMemberInfo } from '@/api/group';
import { stripHtml } from '@shared/richText';

const props = defineProps<{
  visible: boolean;
  conversationType: 'PRIVATE' | 'GROUP';
  targetId: number;
  title: string;
  members?: GroupMemberInfo[];
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'locate', clientMsgId: string): void;
}>();

/** 分类标签（音乐 / 小程序 / 视频号当前消息模型不支持，不展示空入口） */
const tabs = computed<{ key: MessageRecordCategory; label: string }[]>(() => [
  { key: 'FILE', label: '文件' },
  { key: 'IMAGE_VIDEO', label: '图片与视频' },
  { key: 'LINK', label: '链接' },
  { key: 'DATE', label: '日期' },
  ...(props.conversationType === 'GROUP'
    ? [{ key: 'MEMBER' as MessageRecordCategory, label: '群成员' }]
    : []),
]);

const activeTab = ref<MessageRecordCategory>('FILE');
const keyword = ref('');
const items = ref<MessageHistoryItem[]>([]);
const loading = ref(false);
const hasMore = ref(true);
const selectedDate = ref('');
const selectedMemberId = ref<number | null>(null);

const currentMemberName = computed(() => {
  const m = (props.members ?? []).find((x) => x.userId === selectedMemberId.value);
  return m ? (m.groupNickname || m.remark || m.nickname) : '';
});

watch(
  () => props.visible,
  (v) => {
    if (v) {
      activeTab.value = 'FILE';
      keyword.value = '';
      selectedDate.value = '';
      selectedMemberId.value = null;
      void reload();
    }
  },
);

watch([activeTab, selectedDate, selectedMemberId], () => {
  if (props.visible) void reload();
});

async function reload(): Promise<void> {
  items.value = [];
  hasMore.value = true;
  await loadPage(true);
}

async function loadPage(reset = false): Promise<void> {
  if (loading.value) return;
  loading.value = true;
  try {
    const beforeId = reset ? undefined : items.value[items.value.length - 1]?.serverMsgId;
    const rows = await fetchMessageRecords({
      conversationType: props.conversationType,
      targetId: props.targetId,
      category: activeTab.value,
      keyword: keyword.value.trim() || undefined,
      senderId: activeTab.value === 'MEMBER' ? selectedMemberId.value ?? undefined : undefined,
      date: activeTab.value === 'DATE' ? selectedDate.value || undefined : undefined,
      beforeId,
      limit: 30,
    });
    if (reset) items.value = rows;
    else items.value.push(...rows);
    hasMore.value = rows.length >= 30;
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '加载聊天记录失败');
    hasMore.value = false;
  } finally {
    loading.value = false;
  }
}

function close(): void {
  emit('update:visible', false);
}

function contentPreview(m: MessageHistoryItem): string {
  if (m.msgType === 'FILE') {
    const name = m.mediaInfo?.fileName ?? m.content ?? '';
    const mime = (m.mediaInfo?.mimeType ?? '').toLowerCase();
    const isImage = mime.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp|svg|heic)$/i.test(name);
    return `${isImage ? '[图片]' : '[文件]'} ${name}`;
  }
  if (m.msgType === 'VIDEO') return `[视频] ${m.mediaInfo?.fileName ?? ''}`;
  if (m.msgType === 'VOICE') return `[语音 ${m.mediaInfo?.duration ?? 0}″]`;
  if (m.msgType === 'EMOJI') return '[表情]';
  if (m.msgType === 'CALL') return '[通话]';
  const text = stripHtml(m.content ?? '');
  return text.length > 120 ? `${text.slice(0, 120)}…` : text;
}

function formatTime(ts: number): string {
  if (!ts) return '';
  const d = new Date(ts);
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} `
    + `${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function senderName(m: MessageHistoryItem): string {
  if (activeTab.value === 'MEMBER') {
    return (props.members ?? []).find((x) => x.userId === m.senderId)?.nickname
      || m.senderNickname || '';
  }
  return m.senderNickname || '';
}

function onLocate(m: MessageHistoryItem): void {
  emit('locate', m.clientMsgId);
  close();
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="`${title}的聊天记录`"
    width="720"
    top="6vh"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="records">
      <div class="records-search">
        <el-input
          v-model="keyword"
          placeholder="搜索聊天记录"
          :prefix-icon="Search"
          clearable
          @keyup.enter="reload"
        />
        <el-button type="primary" @click="reload">搜索</el-button>
      </div>

      <div class="records-tabs">
        <button
          v-for="t in tabs"
          :key="t.key"
          type="button"
          class="tab"
          :class="{ active: activeTab === t.key }"
          @click="activeTab = t.key"
        >
          {{ t.label }}
        </button>
      </div>

      <div v-if="activeTab === 'DATE'" class="filter-row">
        <el-date-picker
          v-model="selectedDate"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="选择日期"
        />
      </div>

      <div v-if="activeTab === 'MEMBER'" class="filter-row">
        <el-select
          v-model="selectedMemberId"
          placeholder="选择群成员"
          filterable
          style="width: 220px"
        >
          <el-option
            v-for="m in members ?? []"
            :key="m.userId"
            :label="m.groupNickname || m.remark || m.nickname"
            :value="m.userId"
          />
        </el-select>
        <span v-if="currentMemberName" class="hint">
          仅显示 {{ currentMemberName }} 发送的消息
        </span>
      </div>

      <div v-loading="loading" class="records-list">
        <div v-for="m in items" :key="m.clientMsgId" class="record-item">
          <div class="record-main">
            <div class="record-meta">
              <span class="name">{{ senderName(m) }}</span>
              <span class="time">{{ formatTime(m.sendTime) }}</span>
            </div>
            <div class="record-content">{{ contentPreview(m) }}</div>
          </div>
          <button type="button" class="locate-btn" @click="onLocate(m)">定位到聊天位置</button>
        </div>
        <el-empty
          v-if="!loading && items.length === 0"
          description="暂无该类型的聊天记录"
          :image-size="60"
        />
      </div>

      <div v-if="hasMore" class="records-more">
        <el-button size="small" :loading="loading" @click="loadPage(false)">加载更多</el-button>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.records {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.records-search {
  display: flex;
  gap: var(--space-2);
}

.records-tabs {
  display: flex;
  gap: 4px;
  border-bottom: var(--border-width) solid var(--border-color-light);

  .tab {
    padding: 6px 12px;
    border: none;
    border-bottom: 2px solid transparent;
    background: transparent;
    color: var(--text-secondary);
    font-size: 13px;
    cursor: pointer;

    &:hover {
      color: var(--text-primary);
    }

    &.active {
      color: var(--accent-primary);
      border-bottom-color: var(--accent-primary);
    }
  }
}

.filter-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 4px 0;

  .hint {
    font-size: 12px;
    color: var(--text-tertiary);
  }
}

.records-list {
  max-height: 50vh;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 4px 0;
}

.record-item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: 8px 10px;
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color-light);

  .record-main {
    flex: 1;
    min-width: 0;
  }

  .record-meta {
    display: flex;
    gap: 8px;
    font-size: 11px;
    color: var(--text-tertiary);
    margin-bottom: 2px;

    .name {
      color: var(--text-secondary);
    }
  }

  .record-content {
    font-size: 13px;
    color: var(--text-primary);
    line-height: 1.5;
    word-break: break-word;
  }

  .locate-btn {
    flex-shrink: 0;
    padding: 2px 6px;
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--accent-primary);
    font-size: 12px;
    cursor: pointer;

    &:hover {
      background: var(--accent-primary-soft);
    }
  }
}

.records-more {
  text-align: center;
}
</style>
