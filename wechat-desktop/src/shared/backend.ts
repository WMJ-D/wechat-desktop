/**
 * 后端地址默认值（renderer 与 vite 构建共用）
 *
 * 放在 shared 下是为了让 vite.config.ts（Node 侧）也能引用，
 * 保证「请求地址」与「CSP 白名单」始终来自同一处，不会各改各的。
 */

/** 默认后端 API 基址 */
export const DEFAULT_API_BASE_URL = 'http://192.168.91.12:8080/api/v1';

/** 从 API 基址取来源（scheme://host:port），解析失败返回空串 */
export function originOf(baseUrl: string): string {
  try {
    const u = new URL(baseUrl);
    return `${u.protocol}//${u.host}`;
  } catch {
    return '';
  }
}

/** WebSocket 来源（http → ws，https → wss） */
export function wsOriginOf(baseUrl: string): string {
  try {
    const u = new URL(baseUrl);
    const scheme = u.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${scheme}//${u.host}`;
  } catch {
    return '';
  }
}
