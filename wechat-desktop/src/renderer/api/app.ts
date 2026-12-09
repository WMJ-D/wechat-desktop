import { http } from '@/services/http';
import { API_BASE_URL } from '@/utils/apiUrl';

/** 服务端发布的版本信息（来自后端 release/version.json） */
export interface AppVersionInfo {
  /** 最新版本号 */
  version: string;
  /** 安装包文件名 */
  fileName?: string;
  /** 安装包字节数 */
  size?: number;
  /** 发布时间 */
  publishedAt?: string;
  /** 更新说明 */
  notes?: string;
  /** 是否强制更新 */
  mandatory?: boolean;
  /** 下载地址（相对路径） */
  downloadUrl?: string;
}

/**
 * 探针：获取后端发布的最新版本信息。
 * 未部署版本清单时服务端返回 data=null，这里同样返回 null（表示无可用更新）。
 */
export async function fetchAppVersion(): Promise<AppVersionInfo | null> {
  const data = await http.get<AppVersionInfo | null>('/app/version');
  if (!data || !data.version) return null;
  return data;
}

/** 安装包绝对下载地址 */
export function appDownloadUrl(info: AppVersionInfo): string {
  const path = info.downloadUrl ?? '/app/download';
  if (/^https?:\/\//i.test(path)) return path;
  const base = API_BASE_URL.replace(/\/api\/v1\/?$/i, '');
  return `${base}${path.startsWith('/') ? '' : '/'}${path}`;
}
