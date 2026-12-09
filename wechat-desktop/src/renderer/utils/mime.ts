/**
 * MIME 类型推断工具
 *
 * 服务端落库的 media_asset.mime_type 来自客户端声明的类型，
 * 桌面端上传时 Blob 没有声明类型，服务端只能记 application/octet-stream，
 * 该类型无法让浏览器解码音视频，因此音视频一律以扩展名推断为准。
 */

/** 通用二进制类型：不能用来给 Blob 定型 */
export const GENERIC_MIME = 'application/octet-stream';

const MIME_BY_EXTENSION: Record<string, string> = {
  // 图片
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  gif: 'image/gif',
  webp: 'image/webp',
  bmp: 'image/bmp',
  svg: 'image/svg+xml',
  avif: 'image/avif',
  heic: 'image/heic',
  // 视频
  mp4: 'video/mp4',
  m4v: 'video/mp4',
  mov: 'video/quicktime',
  webm: 'video/webm',
  mkv: 'video/x-matroska',
  avi: 'video/x-msvideo',
  // 音频
  mp3: 'audio/mpeg',
  wav: 'audio/wav',
  m4a: 'audio/mp4',
  ogg: 'audio/ogg',
  aac: 'audio/aac',
  // 文档
  pdf: 'application/pdf',
  txt: 'text/plain',
  json: 'application/json',
  zip: 'application/zip',
};

/** 按文件名/扩展名推断 MIME 类型，无法识别时返回通用二进制类型 */
export function guessMimeType(fileName?: string): string {
  const name = (fileName ?? '').toLowerCase();
  const ext = name.split('.').pop() ?? '';
  return MIME_BY_EXTENSION[ext] ?? GENERIC_MIME;
}

/** 是否为通用二进制类型（不可用于音视频解码） */
export function isGenericMime(mime?: string): boolean {
  if (!mime) return true;
  return mime.toLowerCase() === GENERIC_MIME;
}
