import { defineConfig, loadEnv, type Plugin } from 'vite';
import vue from '@vitejs/plugin-vue';
import { fileURLToPath, URL } from 'node:url';
import { DEFAULT_API_BASE_URL, originOf, wsOriginOf } from './src/shared/backend';

/**
 * 按后端地址生成 CSP 白名单。
 * 后端来源必须与 renderer 的请求地址一致，否则浏览器会拦截 API / WebSocket / 头像。
 */
function cspBackendOrigin(apiBaseUrl: string): Plugin {
  const httpOrigin = originOf(apiBaseUrl);
  const wsOrigin = wsOriginOf(apiBaseUrl);
  return {
    name: 'csp-backend-origin',
    transformIndexHtml(html) {
      const policy = [
        "default-src 'self'",
        "script-src 'self'",
        "style-src 'self' 'unsafe-inline'",
        `img-src 'self' data: blob: http://localhost:* ws://localhost:* ${httpOrigin} ${wsOrigin}`,
        `media-src 'self' blob: http://localhost:* ${httpOrigin}`,
        `connect-src 'self' http://localhost:* ws://localhost:* wss: https: ${httpOrigin} ${wsOrigin}`,
        "font-src 'self' data:",
      ]
        .join('; ')
        .replace(/\s+/g, ' ')
        .trim();
      return html.replace('__CSP__', policy);
    },
  };
}

// 渲染进程开发服务器
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const apiBaseUrl = env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL;

  return {
    plugins: [vue(), cspBackendOrigin(apiBaseUrl)],
    root: './src/renderer',
    publicDir: '../../public',
    base: './',
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src/renderer', import.meta.url)),
        '@shared': fileURLToPath(new URL('./src/shared', import.meta.url)),
      },
    },
    server: {
      port: 5174,
      strictPort: false,
      host: '127.0.0.1',
    },
    build: {
      outDir: '../../dist',
      emptyOutDir: true,
      sourcemap: false,
      rollupOptions: {
        output: {
          manualChunks: {
            vendor: ['vue', 'vue-router', 'pinia', 'axios'],
            element: ['element-plus'],
          },
        },
      },
    },
  };
});
