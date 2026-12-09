/**
 * 后端地址解析
 *
 * 前端默认连局域网内的后端服务；可用环境变量覆盖：
 *   VITE_API_BASE_URL —— 后端 API 基址，如 http://192.168.91.12:8080/api/v1
 *   VITE_WS_URL       —— WebSocket 地址，如 ws://192.168.91.12:8080/ws
 *
 * 服务端部分地址（登录响应里的 wsUrl、头像 URL）是按 localhost 写死的，
 * 前端连远程后端时必须按基址改写主机名，否则会连到自己机器上。
 */
import { DEFAULT_API_BASE_URL } from '@shared/backend';

/** 后端 API 基址 */
export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL;

/** 回环地址：出现这些主机名时需要按基址改写 */
const LOOPBACK_HOSTS = ['localhost', '127.0.0.1', '0.0.0.0', '::1'];

/** 基址的主机名与端口（非回环时说明前端连的是远程后端） */
function apiHost(): { hostname: string; port: string } | null {
  try {
    const u = new URL(API_BASE_URL);
    return { hostname: u.hostname, port: u.port };
  } catch {
    return null;
  }
}

/** 是否需要改写：基址非回环，且目标地址是回环 */
function shouldRewrite(targetHost: string): boolean {
  const host = apiHost();
  if (!host) return false;
  if (LOOPBACK_HOSTS.includes(host.hostname)) return false;
  return LOOPBACK_HOSTS.includes(targetHost);
}

/**
 * WebSocket 地址。
 * 服务端登录响应里的 wsUrl 固定写的是 ws://localhost:port/ws，
 * 前端连远程后端时必须换成基址的主机名。
 */
export function resolveWsUrl(serverWsUrl?: string): string {
  const configured = import.meta.env.VITE_WS_URL;
  if (configured) return configured;
  if (!serverWsUrl) return '';
  try {
    const ws = new URL(serverWsUrl);
    if (!shouldRewrite(ws.hostname)) return serverWsUrl;
    const host = apiHost()!;
    ws.hostname = host.hostname;
    if (host.port) ws.port = host.port;
    return ws.toString();
  } catch {
    return serverWsUrl;
  }
}

/** 服务端返回的绝对资源地址（头像等）按基址改写主机名 */
export function resolveAssetUrl(url?: string | null): string | undefined {
  if (!url) return undefined;
  try {
    const u = new URL(url);
    if (!shouldRewrite(u.hostname)) return url;
    const host = apiHost()!;
    u.hostname = host.hostname;
    if (host.port) u.port = host.port;
    return u.toString();
  } catch {
    return url;
  }
}
