import { defineStore } from 'pinia';
import type { CurrentUser } from '@shared/types';
import { getProfile } from '@/api/user';
import { resolveAssetUrl, resolveWsUrl } from '@/utils/apiUrl';

interface UserState {
  token: string;
  user: CurrentUser | null;
  wsUrl: string;
}

const TOKEN_KEY = 'wechat_token';
const USER_KEY = 'wechat_user';
const WS_URL_KEY = 'wechat_ws_url';

/** JWT 至少包含两个点（header.payload.signature）；否则后端会报 Found: 0 */
function isCompactJwt(token: string): boolean {
  const parts = token.split('.');
  return parts.length === 3 && parts.every((p) => p.length > 0);
}

export const useUserStore = defineStore('user', {
  state: (): UserState => ({
    token: '',
    user: null,
    wsUrl: '',
  }),
  getters: {
    isLoggedIn: (s) => !!s.token && !!s.user,
    userId: (s) => s.user?.userId ?? 0,
    nickname: (s) => s.user?.nickname ?? '',
  },
  actions: {
    setSession(token: string, user: CurrentUser, wsUrl: string) {
      this.token = token;
      // 服务端返回的头像/WS 地址可能写死 localhost，统一按后端基址改写
      this.user = { ...user, avatar: resolveAssetUrl(user.avatar) };
      this.wsUrl = resolveWsUrl(wsUrl);
      localStorage.setItem(TOKEN_KEY, token);
      localStorage.setItem(USER_KEY, JSON.stringify(this.user));
      localStorage.setItem(WS_URL_KEY, this.wsUrl);
    },
    clearSession() {
      this.token = '';
      this.user = null;
      this.wsUrl = '';
      localStorage.removeItem(TOKEN_KEY);
      localStorage.removeItem(USER_KEY);
      localStorage.removeItem(WS_URL_KEY);
    },
    /**
     * 刷新本人资料（头像、昵称等）。
     * localStorage 里的是登录那一刻的快照，用户改头像后不会自动更新，
     * 因此启动时从服务端拉一次最新资料。
     */
    async refreshProfile(): Promise<void> {
      if (!this.token || !this.user) return;
      try {
        const profile = await getProfile();
        this.user = {
          ...this.user,
          nickname: profile.nickname ?? this.user.nickname,
          avatar: profile.avatar ?? this.user.avatar,
        };
        localStorage.setItem(USER_KEY, JSON.stringify(this.user));
      } catch {
        // 服务端不可用时保留本地快照
      }
    },
    /** 应用启动时尝试恢复登录态 */
    async tryRestoreSession() {
      const token = localStorage.getItem(TOKEN_KEY);
      const userStr = localStorage.getItem(USER_KEY);
      const wsUrl = localStorage.getItem(WS_URL_KEY);
      if (token && userStr && wsUrl) {
        if (!isCompactJwt(token)) {
          console.warn('本地登录态不是有效 JWT，已清除');
          this.clearSession();
          return;
        }
        try {
          this.token = token;
          const restored = JSON.parse(userStr) as CurrentUser;
          // 旧版本存的是 localhost 地址，这里按当前后端基址改写
          this.user = { ...restored, avatar: resolveAssetUrl(restored.avatar) };
          this.wsUrl = resolveWsUrl(wsUrl);
          localStorage.setItem(USER_KEY, JSON.stringify(this.user));
          localStorage.setItem(WS_URL_KEY, this.wsUrl);
          if (this.user) {
            await window.wechat.db.init(this.user.userId);
          }
        } catch (e) {
          console.error('恢复登录态失败', e);
          this.clearSession();
        }
      }
    },
  },
});