<script setup lang="ts">
/**
 * 本地聊天记录检索面板（纯本地 SQLite 全文检索）。
 * 命中项展示内容摘要、所属会话与时间，点击后由父组件定位到原消息。
 */
import { onBeforeUnmount, ref, watch } from 'vue';
import { Search, Close } from '@element-plus/icons-vue';
import { useChatStore } from '@/store/chat';
import type { LocalMessage } from '@shared/types';

const emit = defineEmits<{
  (e: 'select', msg: LocalMessage): void;
}>();

const chatStore = useChatStore();
const keyword = ref('');
let timer: number | undefined;

function doSearch(kw: string): void {
  // 取消未触发的防抖定时器，避免回车与防抖重复检索
  if (timer) {
    window.clearTimeout(timer);
    timer = undefined;
  }
  if (!kw.trim()) {
    chatStore.clearSearch();
    return;
  }
  void chatStore.search(kw);
}

/** 输入防抖，避免逐字触发本地检索 */
watch(keyword, (v) => {
  if (timer) window.clearTimeout(timer);
  timer = window.setTimeout(() => doSearch(v), 300);
});

onBeforeUnmount(() => {
  if (timer) window.clearTimeout(timer);
});

function onClear(): void {
  keyword.value = '';
  chatStore.clearSearch();
}

/** 所属会话名称 */
function convName(msg: LocalMessage): string {
  const conv = chatStore.conversations.find((c) => c.conversationId === msg.conversationId);
  return conv?.targetName ?? '未知会话';
}

/** 内容摘要：文件消息展示文件名，其余展示正文 */
function summary(msg: LocalMessage): string {
  if (msg.msgType === 'FILE') {
    return msg.mediaInfo?.fileName ?? msg.content ?? '';
  }
  if (msg.msgType === 'VIDEO') {
    return msg.mediaInfo?.fileName ?? msg.content ?? '[视频]';
  }
  return msg.content ?? `[${msg.msgType}]`;
}

function formatTime(ts: number): string {
  const d = new Date(ts);
  const now = new Date();
  if (d.toDateString() === now.toDateString()) {
    return d.toTimeString().slice(0, 5);
  }
  return `${d.getMonth() + 1}-${d.getDate()} ${d.toTimeString().slice(0, 5)}`;
}
</script>

<template>
  <div class="search-panel">
    <el-input
      v-model="keyword"
      placeholder="搜索本地聊天记录"
      clearable
      @keyup.enter="doSearch(keyword)"
      @clear="onClear"
    >
      <template #prefix>
        <el-icon><Search /></el-icon>
      </template>
    </el-input>

    <div v-if="keyword.trim()" class="search-results">
      <div v-if="chatStore.searching" class="search-tip">搜索中…</div>
      <div v-else-if="chatStore.searchResults.length === 0" class="search-tip">
        未找到匹配的本地记录
      </div>
      <template v-else>
        <div class="search-count">共 {{ chatStore.searchResults.length }} 条结果</div>
        <button
          v-for="m in chatStore.searchResults"
          :key="m.clientMsgId"
          type="button"
          class="search-item"
          @click="emit('select', m)"
        >
          <div class="item-head">
            <span class="item-conv ellipsis">{{ convName(m) }}</span>
            <span class="item-time">{{ formatTime(m.sendTime) }}</span>
          </div>
          <div class="item-content ellipsis">{{ summary(m) }}</div>
        </button>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.search-panel {
  position: relative;
  padding: var(--space-2) var(--space-3);
  border-bottom: var(--border-width) solid var(--border-color-light);

  .search-results {
    position: absolute;
    top: 100%;
    left: 0;
    right: 0;
    z-index: 20;
    max-height: 320px;
    overflow-y: auto;
    padding: var(--space-1);
    background: var(--bg-surface-raised);
    border: var(--border-width) solid var(--border-color-light);
    border-radius: 0 0 var(--radius-md) var(--radius-md);
    box-shadow: var(--shadow-md);
  }

  .search-tip,
  .search-count {
    padding: var(--space-2) var(--space-3);
    font-size: 12px;
    color: var(--text-tertiary);
  }

  .search-item {
    display: block;
    width: 100%;
    padding: var(--space-2) var(--space-3);
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    text-align: left;
    cursor: pointer;
    transition: background var(--duration-fast) var(--ease-standard);

    &:hover {
      background: var(--bg-hover);
    }

    .item-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
      margin-bottom: 2px;
    }
    .item-conv {
      font-size: 12px;
      font-weight: 500;
      color: var(--text-primary);
    }
    .item-time {
      font-size: 11px;
      color: var(--text-tertiary);
      flex-shrink: 0;
    }
    .item-content {
      font-size: 12px;
      color: var(--text-secondary);
    }
  }
}
</style>
