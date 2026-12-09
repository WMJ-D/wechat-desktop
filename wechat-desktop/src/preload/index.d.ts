import type { PreloadApi } from './index';

declare global {
  interface Window {
    wechat: PreloadApi;
  }
}

export {};