/**
 * 富文本清洗与纯文本提取
 *
 * 消息内容允许携带有限的富文本标记，服务端与对端都不可信，
 * 渲染前必须按白名单清洗，避免脚本 / 事件处理器注入。
 */

/** 允许的标签 */
const ALLOWED_TAGS = new Set([
  'B', 'STRONG', 'I', 'EM', 'U', 'S', 'STRIKE', 'SPAN', 'FONT',
  'BR', 'P', 'DIV', 'UL', 'OL', 'LI', 'H1', 'H2', 'H3', 'A',
]);

/** 各标签允许保留的属性 */
const ALLOWED_ATTRS: Record<string, string[]> = {
  SPAN: ['style'],
  FONT: ['color', 'size'],
  A: ['href', 'target', 'rel'],
};

/** style 属性中允许保留的声明 */
const ALLOWED_STYLE_PROPS = ['color', 'font-size', 'font-weight', 'font-style', 'text-decoration', 'font-family'];

/** 清洗 style 属性，只保留允许的声明 */
function sanitizeStyle(style: string): string {
  return style
    .split(';')
    .map((decl) => decl.trim())
    .filter((decl) => {
      const prop = decl.split(':')[0]?.trim().toLowerCase() ?? '';
      return ALLOWED_STYLE_PROPS.includes(prop);
    })
    .map((decl) => {
      const [prop, ...rest] = decl.split(':');
      return `${prop.trim()}:${rest.join(':').trim()}`;
    })
    .join('; ');
}

/**
 * 清洗富文本 HTML：移除脚本/样式等危险标签，剥离不允许的属性。
 * 不在白名单内的标签会被「拆开」保留其文字内容，而不是整段丢弃。
 */
export function sanitizeHtml(html: string): string {
  if (!html) return '';
  const doc = new DOMParser().parseFromString(`<div>${html}</div>`, 'text/html');
  const root = doc.body.firstElementChild;
  if (!root) return '';

  const walk = (node: Element): void => {
    // 先处理子节点，避免移动过程中丢失
    Array.from(node.children).forEach((child) => walk(child));

    Array.from(node.children).forEach((child) => {
      const tag = child.tagName.toUpperCase();
      if (tag === 'SCRIPT' || tag === 'STYLE' || tag === 'IFRAME' || tag === 'OBJECT') {
        child.remove();
        return;
      }
      if (!ALLOWED_TAGS.has(tag)) {
        // 保留文字，丢弃标签
        const text = child.textContent ?? '';
        child.replaceWith(doc.createTextNode(text));
        return;
      }
      // 清理属性
      const allowed = ALLOWED_ATTRS[tag] ?? [];
      Array.from(child.attributes).forEach((attr) => {
        const name = attr.name.toLowerCase();
        if (!allowed.includes(name)) {
          child.removeAttribute(attr.name);
          return;
        }
        if (name === 'style') {
          const cleaned = sanitizeStyle(attr.value);
          if (cleaned) child.setAttribute('style', cleaned);
          else child.removeAttribute('style');
        }
        if (name === 'href') {
          const href = attr.value.trim();
          if (!/^(https?:|mailto:)/i.test(href)) child.removeAttribute('href');
          else {
            child.setAttribute('href', href);
            child.setAttribute('target', '_blank');
            child.setAttribute('rel', 'noopener noreferrer');
          }
        }
      });
    });
  };

  walk(root);
  return root.innerHTML;
}

/**
 * 富文本 → 纯文本（用于会话摘要、系统通知、搜索）
 */
export function htmlToText(html: string): string {
  if (!html) return '';
  // 先转纯文本结构，再取 textContent，避免实体解析差异
  const doc = new DOMParser().parseFromString(`<div>${html}</div>`, 'text/html');
  const root = doc.body.firstElementChild;
  if (!root) return '';
  root.querySelectorAll('br').forEach((br) => br.replaceWith('\n'));
  root.querySelectorAll('p,div,li').forEach((el) => el.append('\n'));
  return (root.textContent ?? '').replace(/\n{3,}/g, '\n\n').trim();
}

/** 是否包含富文本标记（纯文本消息无需按 HTML 渲染） */
export function hasRichMarkup(html: string): boolean {
  return /<(b|strong|i|em|u|s|strike|span|font|br|p|div|ul|ol|li|h[1-3]|a)\b/i.test(html);
}
