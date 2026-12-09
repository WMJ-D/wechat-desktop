/**
 * 富文本纯文本提取（主进程可用，不依赖 DOM）
 *
 * 主进程（SQLite 全文索引）与服务端（会话摘要）都需要把富文本消息
 * 还原成纯文本，这里用正则实现，避免引入 DOM 依赖。
 */

/** 去掉 HTML 标签并还原常见实体 */
export function stripHtml(html: string): string {
  if (!html) return '';
  return html
    .replace(/<br\s*\/?>/gi, ' ')
    .replace(/<\/(p|div|li|h[1-3]|tr)>/gi, ' ')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/&amp;/gi, '&')
    .replace(/[ \t]+/g, ' ')
    .trim();
}
