/**
 * 生成式头像（Identicon）
 *
 * 没有真实头像时使用：按「用户ID / 群ID」散列出稳定的图案与配色。
 * 同一标识每次渲染结果一致（不会因刷新而变脸），不同用户图案差异明显，
 * 比单字母占位好看得多。
 */

export interface IdenticonCell {
  x: number;
  y: number;
}

export interface Identicon {
  /** 5×5 网格中填充的格子 */
  cells: IdenticonCell[];
  /** 背景色 */
  bg: string;
  /** 前景色 */
  fg: string;
}

/** FNV-1a 散列 */
function hashString(input: string): number {
  let hash = 2166136261;
  for (let i = 0; i < input.length; i += 1) {
    hash ^= input.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  return hash >>> 0;
}

/**
 * 生成 identicon：3×5 左半区随机填充后水平镜像，拼成对称图案。
 * @param seed 稳定标识（用户ID、群ID等）
 */
export function buildIdenticon(seed: string | number): Identicon {
  const key = String(seed ?? '');
  const hash = hashString(key.length ? key : '?');
  const hue = hash % 360;
  const bg = `hsl(${hue}, 70%, 94%)`;
  const fg = `hsl(${hue}, 58%, 48%)`;

  // 32 位 LCG，保证跨平台一致
  let state = hash || 1;
  const rand = (): number => {
    state = (Math.imul(state, 1103515245) + 12345) & 0x7fffffff;
    return state / 0x7fffffff;
  };

  const cells: IdenticonCell[] = [];
  for (let y = 0; y < 5; y += 1) {
    for (let x = 0; x < 3; x += 1) {
      if (rand() > 0.45) {
        cells.push({ x, y });
        if (x < 2) cells.push({ x: 4 - x, y });
      }
    }
  }
  // 极端情况下（随机全空/全满）保证图案可辨识
  if (cells.length === 0) cells.push({ x: 2, y: 2 });

  return { cells, bg, fg };
}
