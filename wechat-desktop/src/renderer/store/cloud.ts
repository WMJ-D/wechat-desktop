import { defineStore } from 'pinia';
import { ElMessage } from 'element-plus';
import {
  listCloudFiles, getQuota, deleteCloudFile,
  type CloudFileInfo, type CloudQuota,
} from '@/api/cloud';

interface State {
  files: CloudFileInfo[];
  quota: CloudQuota;
  loading: boolean;
  hasMore: boolean;
}

export const useCloudStore = defineStore('cloud', {
  state: (): State => ({
    files: [],
    quota: { used: 0, total: 1024 * 1024 * 1024 },
    loading: false,
    hasMore: true,
  }),
  getters: {
    quotaPercent(): number {
      if (this.quota.total === 0) return 0;
      return Math.round((this.quota.used / this.quota.total) * 100);
    },
    quotaText(): string {
      return `${formatSize(this.quota.used)} / ${formatSize(this.quota.total)}`;
    },
  },
  actions: {
    async refresh() {
      this.loading = true;
      try {
        const [files, quota] = await Promise.all([
          listCloudFiles(undefined, 50),
          getQuota(),
        ]);
        this.files = files;
        this.quota = quota;
        this.hasMore = files.length >= 50;
      } finally {
        this.loading = false;
      }
    },

    async loadMore() {
      if (!this.hasMore || this.loading) return;
      const beforeId = this.files[this.files.length - 1]?.id;
      if (!beforeId) return;
      this.loading = true;
      try {
        const more = await listCloudFiles(beforeId, 50);
        this.files.push(...more);
        this.hasMore = more.length >= 50;
      } finally {
        this.loading = false;
      }
    },

    async remove(id: number) {
      await deleteCloudFile(id);
      ElMessage.success('已删除');
      this.files = this.files.filter((f) => f.id !== id);
      await this.refresh(); // 刷新配额
    },

    /** 上传成功后添加到列表头 */
    prepend(file: CloudFileInfo) {
      this.files.unshift(file);
      this.quota.used += file.fileSize;
    },
  },
});

export function formatSize(bytes: number): string {
  if (bytes === 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(2)} MB`;
  return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`;
}