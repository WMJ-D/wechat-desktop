<script setup lang="ts">
/**
 * 消息多选底部操作栏（对齐微信：逐条转发 / 合并转发 / 复制 / 收藏 / 保存 / 删除）
 */
import {
  Share, Connection, CopyDocument, Star, Download, Delete, Close,
} from '@element-plus/icons-vue';

defineProps<{
  count: number;
  /** 选中项里是否包含可保存的媒体 */
  canSave?: boolean;
}>();

const emit = defineEmits<{
  (e: 'forward-each'): void;
  (e: 'forward-merge'): void;
  (e: 'copy'): void;
  (e: 'favorite'): void;
  (e: 'save'): void;
  (e: 'delete'): void;
  (e: 'close'): void;
}>();
</script>

<template>
  <div class="multi-bar">
    <div class="multi-count">已选择 {{ count }} 条</div>
    <div class="multi-actions">
      <button type="button" class="multi-btn" @click="emit('forward-each')">
        <el-icon :size="18"><Share /></el-icon>
        <span>逐条转发</span>
      </button>
      <button type="button" class="multi-btn" @click="emit('forward-merge')">
        <el-icon :size="18"><Connection /></el-icon>
        <span>合并转发</span>
      </button>
      <button type="button" class="multi-btn" @click="emit('copy')">
        <el-icon :size="18"><CopyDocument /></el-icon>
        <span>复制</span>
      </button>
      <button type="button" class="multi-btn" @click="emit('favorite')">
        <el-icon :size="18"><Star /></el-icon>
        <span>收藏</span>
      </button>
      <button
        type="button"
        class="multi-btn"
        :class="{ disabled: !canSave }"
        :disabled="!canSave"
        @click="emit('save')"
      >
        <el-icon :size="18"><Download /></el-icon>
        <span>保存</span>
      </button>
      <button type="button" class="multi-btn danger" @click="emit('delete')">
        <el-icon :size="18"><Delete /></el-icon>
        <span>删除</span>
      </button>
    </div>
    <button type="button" class="multi-close" aria-label="退出多选" @click="emit('close')">
      <el-icon :size="18"><Close /></el-icon>
    </button>
  </div>
</template>

<style scoped lang="scss">
.multi-bar {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: 10px 18px;
  background: var(--bg-surface-raised);
  border-top: var(--border-width) solid var(--border-color-light);
  border-radius: var(--chat-input-radius);
  box-shadow: var(--chat-input-shadow);
  margin: var(--chat-input-margin);

  .multi-count {
    font-size: 12px;
    color: var(--text-secondary);
    white-space: nowrap;
  }

  .multi-actions {
    flex: 1;
    display: flex;
    align-items: center;
    gap: 6px;
  }

  .multi-btn {
    display: inline-flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    min-width: 60px;
    padding: 6px 8px;
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--text-primary);
    font-size: 11px;
    cursor: pointer;
    transition: background-color var(--duration-fast) var(--ease-standard);

    &:hover:not(.disabled) {
      background: var(--bg-hover);
      color: var(--accent-primary);
    }

    &.danger {
      color: var(--danger-color);

      &:hover {
        background: var(--danger-soft);
      }
    }

    &.disabled {
      color: var(--text-placeholder);
      cursor: not-allowed;
    }
  }

  .multi-close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 28px;
    height: 28px;
    padding: 0;
    border: none;
    border-radius: var(--radius-full);
    background: transparent;
    color: var(--text-secondary);
    cursor: pointer;

    &:hover {
      background: var(--bg-hover);
      color: var(--text-primary);
    }
  }
}
</style>
