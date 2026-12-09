import { http } from '@/services/http';
import { API_BASE_URL } from '@/utils/apiUrl';

export interface MediaUploadResult {
  fileId: string;
}

/**
 * 简单直传（小文件 < 50MB）
 * @param onProgress 上传进度回调（0-100），由 http.upload 的 onUploadProgress 透传
 */
export function uploadMediaDirect(
  file: File | Blob,
  bizType = 1,
  fileName?: string,
  onProgress?: (pct: number) => void,
) {
  const form = new FormData();
  form.append('file', file, fileName);
  form.append('bizType', String(bizType));
  return http.upload<MediaUploadResult>('/media/upload', form, onProgress);
}

/** 初始化分片上传 */
export function initChunkUpload(fileName: string, fileSize: number, md5?: string, bizType = 1) {
  return http.post<{ uploadId: string; chunkSize: number; totalChunks: number }>(
    `/media/upload-init?bizType=${bizType}&fileName=${encodeURIComponent(fileName)}&fileSize=${fileSize}${md5 ? `&md5=${md5}` : ''}`,
  );
}

/** 上传分片 */
export function uploadChunk(uploadId: string, chunkIndex: number, chunk: Blob) {
  const form = new FormData();
  form.append('uploadId', uploadId);
  form.append('chunkIndex', String(chunkIndex));
  form.append('chunk', chunk);
  return http.upload<void>('/media/upload-chunk', form);
}

/** 完成上传 */
export function completeUpload(uploadId: string) {
  return http.post<{ fileUuid: string; fileSize: number; fileMd5: string }>(
    `/media/upload-complete?uploadId=${uploadId}`,
  );
}

/** 媒体下载 URL */
export function mediaDownloadUrl(fileUuid: string): string {
  return `${API_BASE_URL}/media/${fileUuid}/download`;
}

/**
 * 带鉴权下载媒体。
 * 下载接口要求 Authorization 头，直接用裸 URL 会 401，因此走 http.download 获取 Blob。
 */
export async function downloadMedia(
  fileUuid: string,
  onProgress?: (pct: number) => void,
): Promise<Blob> {
  const blob = await http.download(mediaDownloadUrl(fileUuid), onProgress);
  // 后端业务异常以 HTTP 200 + JSON 返回，Blob 响应里需要单独识别
  if (blob.type.includes('json')) {
    const text = await blob.text();
    let message = '内容暂不可用，请重试';
    try {
      const body = JSON.parse(text) as { message?: string };
      if (body?.message) message = body.message;
    } catch {
      // 非 JSON 错误体，保留默认提示
    }
    throw new Error(message);
  }
  return blob;
}

/** 触发本地下载（Blob → 临时对象 URL） */
export function triggerBlobDownload(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  // 延迟回收，确保下载已开始
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}