import { defineStore } from 'pinia';
import { ElMessage } from 'element-plus';
import { fetchAppVersion, appDownloadUrl, type AppVersionInfo } from '@/api/app';
import { compareVersion } from '@/utils/version';

interface State {
  /** 服务端发布的更高版本（无更新时为 null） */
  latest: AppVersionInfo | null;
  /** 正在探针 */
  checking: boolean;
  /** 当前客户端版本（来自 Electron app.getVersion） */
  currentVersion: string;
}

/**
 * 版本更新：前端向后端探针获取最新版本号，
 * 与当前客户端版本比较，有新版本时在侧栏左下角提示。
 */
export const useUpdateStore = defineStore('update', {
  state: (): State => ({
    latest: null,
    checking: false,
    currentVersion: '',
  }),
  getters: {
    /** 是否存在新版本 */
    hasUpdate: (s) =>
      !!s.latest && !!s.currentVersion && compareVersion(s.latest.version, s.currentVersion) > 0,
    /** 是否强制更新 */
    mandatory: (s) => !!s.latest?.mandatory,
    /** 新版本说明 */
    notes: (s) => s.latest?.notes ?? '',
  },
  actions: {
    /** 初始化：读取本地版本号后探针一次 */
    async init(): Promise<void> {
      try {
        this.currentVersion = await window.wechat.app.getVersion();
      } catch {
        this.currentVersion = '';
      }
      await this.check();
    },

    /**
     * 探针检查更新。
     * 网络不通或后端未部署版本清单时静默失败，不打扰用户。
     */
    async check(): Promise<void> {
      if (this.checking) return;
      this.checking = true;
      try {
        const info = await fetchAppVersion();
        this.latest =
          info && this.currentVersion && compareVersion(info.version, this.currentVersion) > 0
            ? info
            : null;
      } catch {
        this.latest = null;
      } finally {
        this.checking = false;
      }
    },

    /** 下载安装包（主进程直接落盘到系统下载目录） */
    async download(): Promise<void> {
      if (!this.latest) return;
      try {
        await window.wechat.app.download(
          appDownloadUrl(this.latest),
          this.latest.fileName,
        );
        ElMessage.success(`已开始下载 ${this.latest.fileName || '安装包'}`);
      } catch (e: unknown) {
        ElMessage.error((e as Error).message || '下载失败，请稍后重试');
      }
    },
  },
});
