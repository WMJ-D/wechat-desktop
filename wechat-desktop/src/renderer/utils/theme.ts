/**
 * 主题引擎：三种视觉风格（标准 / 液态玻璃 / 新拟态）
 *
 * 设计要点：
 * 1. 令牌分层：基础色板 → 语义令牌 → 组件令牌，三套主题只覆盖语义层与组件层
 * 2. 切换机制：<html data-theme="glass"> 驱动 CSS 变量覆盖，无需重渲染组件
 * 3. 持久化：localStorage 保存用户选择，启动时在挂载前写入避免闪烁
 */

export type ThemeId = 'standard' | 'glass' | 'neumorphism';

export interface ThemeMeta {
  id: ThemeId;
  name: string;
  description: string;
  /** 预览用色（设置面板中的缩略图） */
  preview: { bg: string; surface: string; accent: string; shadow: string };
}

export const THEMES: ThemeMeta[] = [
  {
    id: 'standard',
    name: '标准风格',
    description: '经典扁平配色，清晰锐利，适合高信息密度场景',
    preview: { bg: '#f5f7fa', surface: '#ffffff', accent: '#409eff', shadow: '#dcdfe6' },
  },
  {
    id: 'glass',
    name: '液态玻璃',
    description: '半透明磨砂玻璃质感，背景光晕折射，层次通透',
    preview: { bg: '#eef2ff', surface: 'rgba(255,255,255,0.55)', accent: '#6366f1', shadow: '#a5b4fc' },
  },
  {
    id: 'neumorphism',
    name: '新拟态',
    description: '同色系浮雕质感，柔和投影与内阴影，立体克制',
    preview: { bg: '#e8ecf3', surface: '#e8ecf3', accent: '#5b7cfa', shadow: '#c3ccdb' },
  },
];

export const THEME_STORAGE_KEY = 'wechat_theme';

/** 默认主题：未保存过偏好、或保存值无效时使用 */
export const DEFAULT_THEME: ThemeId = 'neumorphism';

export function isThemeId(value: unknown): value is ThemeId {
  return value === 'standard' || value === 'glass' || value === 'neumorphism';
}

/** 读取已保存的主题，无效值回落到默认主题 */
export function readStoredTheme(): ThemeId {
  try {
    const raw = localStorage.getItem(THEME_STORAGE_KEY);
    return isThemeId(raw) ? raw : DEFAULT_THEME;
  } catch {
    return DEFAULT_THEME;
  }
}

/**
 * 把语义令牌解析成 #rrggbb 字面颜色。
 * 标题栏覆盖层（titleBarOverlay）只接受字面颜色，而令牌可能是 var() 引用，
 * 因此借一个探针元素让浏览器算出最终值。
 */
function resolveTokenColor(token: string): string | undefined {
  if (typeof document === 'undefined' || !document.body) return undefined;
  const probe = document.createElement('span');
  probe.style.color = `var(${token})`;
  probe.style.display = 'none';
  document.body.appendChild(probe);
  const value = getComputedStyle(probe).color;
  probe.remove();
  const m = value.match(/rgba?\(\s*(\d+)[,\s]+(\d+)[,\s]+(\d+)/i);
  if (!m) return undefined;
  return `#${[m[1], m[2], m[3]].map((n) => Number(n).toString(16).padStart(2, '0')).join('')}`;
}

/** 让系统标题栏的控制按钮跟随当前主题配色（仅 Windows 生效，其余平台静默忽略） */
function syncTitleBarOverlay(): void {
  const color = resolveTokenColor('--titlebar-bg');
  const symbolColor = resolveTokenColor('--titlebar-symbol');
  if (!color || !symbolColor) return;
  void window.wechat?.window?.setTitleBarOverlay({ color, symbolColor })?.catch(() => {
    // 非 Windows 平台或窗口已销毁时忽略
  });
}

/** 把主题写入 DOM，供 CSS 变量选择器使用 */
export function applyThemeToDom(theme: ThemeId): void {
  const root = document.documentElement;
  root.setAttribute('data-theme', theme);
  // 液态玻璃依赖 backdrop-filter，需显式声明以获得独立层与正确的层叠上下文
  root.classList.toggle('theme-glass', theme === 'glass');
  root.classList.toggle('theme-neumorphism', theme === 'neumorphism');
  syncTitleBarOverlay();
}

/** 首屏前同步应用，避免主题闪烁 */
export function bootstrapTheme(): ThemeId {
  const theme = readStoredTheme();
  applyThemeToDom(theme);
  return theme;
}
