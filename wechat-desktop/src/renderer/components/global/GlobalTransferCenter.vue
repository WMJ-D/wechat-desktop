<script setup lang="ts">
/**
 * 全局传输任务中心：统一展示上传/下载进度、失败与人工重试
 * 在系统顶层挂载，通过 useTransferStore 管理任务
 */
import { computed } from 'vue';
import { useTransferStore } from '@/store/transfer';
import { CircleClose, Refresh, Document } from '@element-plus/icons-vue';

const transferStore = useTransferStore();
const visible = computed(() => transferStore.tasks.length > 0);

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`;
}
</script>

<template>
  <el-drawer
    v-model="visible"
    title="传输任务"
    direction="rtl"
    size="360"
    :modal="false"
    :close-on-click-modal="false"
    class="transfer-center"
  >
    <div class="task-list">
      <div
        v-for="task in transferStore.tasks"
        :key="task.id"
        class="task-item"
        :class="`status-${task.status.toLowerCase()}`"
      >
        <el-icon class="task-icon"><Document /></el-icon>
        <div class="flex-1">
          <div class="task-name ellipsis">{{ task.fileName }}</div>
          <div class="task-info">
            <span>{{ formatSize(task.loaded) }} / {{ formatSize(task.total) }}</span>
            <span>{{ task.progress }}%</span>
          </div>
          <el-progress
            :percentage="task.progress"
            :status="task.status === 'FAILED' ? 'exception' : undefined"
            :stroke-width="6"
          />
          <div v-if="task.status === 'FAILED'" class="task-error">
            {{ task.errorMsg || '传输失败' }}
          </div>
        </div>
        <div class="task-actions">
          <el-button
            v-if="task.status === 'FAILED'"
            :icon="Refresh"
            size="small"
            circle
            @click="transferStore.retry(task.id)"
          />
          <el-button
            :icon="CircleClose"
            size="small"
            circle
            text
            @click="transferStore.remove(task.id)"
          />
        </div>
      </div>
      <el-empty v-if="transferStore.tasks.length === 0" description="暂无任务" />
    </div>
  </el-drawer>
</template>

<style scoped lang="scss">
.task-list {
  padding: 8px;
}
.task-item {
  display: flex;
  gap: 12px;
  padding: 12px;
  border-radius: var(--radius-md);
  background: var(--bg-surface-sunken);
  margin-bottom: 8px;

  .task-icon {
    font-size: 24px;
    color: var(--text-secondary);
  }
  .task-name {
    font-weight: 500;
    margin-bottom: 4px;
  }
  .task-info {
    display: flex;
    justify-content: space-between;
    font-size: 12px;
    color: var(--text-secondary);
    margin-bottom: 4px;
  }
  .task-error {
    font-size: 12px;
    color: var(--danger-color);
    margin-top: 4px;
  }
  .task-actions {
    display: flex;
    flex-direction: column;
    gap: 4px;
  }
}
</style>