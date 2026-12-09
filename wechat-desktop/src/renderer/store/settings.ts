import { defineStore } from 'pinia';
import {
  applyThemeToDom,
  DEFAULT_THEME,
  readStoredTheme,
  THEME_STORAGE_KEY,
  type ThemeId,
} from '@/utils/theme';

interface SettingsState {
  /** 当前视觉主题 */
  theme: ThemeId;
}

export const useSettingsStore = defineStore('settings', {
  state: (): SettingsState => ({
    theme: DEFAULT_THEME,
  }),
  actions: {
    /** 从本地存储恢复主题偏好（应用启动时调用） */
    restoreTheme() {
      this.theme = readStoredTheme();
      applyThemeToDom(this.theme);
    },
    /** 切换主题并持久化 */
    setTheme(theme: ThemeId) {
      this.theme = theme;
      applyThemeToDom(theme);
      try {
        localStorage.setItem(THEME_STORAGE_KEY, theme);
      } catch (e) {
        console.warn('主题偏好保存失败', e);
      }
    },
  },
});
