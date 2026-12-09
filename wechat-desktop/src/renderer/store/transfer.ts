import { defineStore } from 'pinia';

export type TransferStatus = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED';

export interface TransferTask {
  id: string;
  fileName: string;
  total: number;
  loaded: number;
  progress: number;
  status: TransferStatus;
  errorMsg?: string;
  retryFn?: () => Promise<void>;
}

interface State {
  tasks: TransferTask[];
}

export const useTransferStore = defineStore('transfer', {
  state: (): State => ({
    tasks: [],
  }),
  actions: {
    add(task: Omit<TransferTask, 'progress' | 'loaded' | 'status'> & { status?: TransferStatus }) {
      this.tasks.unshift({
        ...task,
        loaded: 0,
        progress: 0,
        status: task.status ?? 'PENDING',
      });
    },
    update(id: string, patch: Partial<TransferTask>) {
      const t = this.tasks.find((x) => x.id === id);
      if (t) {
        Object.assign(t, patch);
        if (patch.loaded !== undefined && t.total > 0) {
          t.progress = Math.min(100, Math.round((t.loaded / t.total) * 100));
        }
      }
    },
    remove(id: string) {
      const idx = this.tasks.findIndex((x) => x.id === id);
      if (idx >= 0) this.tasks.splice(idx, 1);
    },
    async retry(id: string) {
      const t = this.tasks.find((x) => x.id === id);
      if (t?.retryFn) {
        t.status = 'RUNNING';
        t.errorMsg = undefined;
        try {
          await t.retryFn();
        } catch (e) {
          t.status = 'FAILED';
          t.errorMsg = e instanceof Error ? e.message : '重试失败';
        }
      }
    },
  },
});