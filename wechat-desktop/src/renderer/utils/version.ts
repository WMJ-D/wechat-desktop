/**
 * 版本号比较
 *
 * 支持 "1.2.3"、"v1.2.3"、"1.2.3-beta.1" 这类常见写法：
 * 先按分隔符拆出数字段逐段比较，数字段相同则再比较预发布标记
 * （预发布版本视为低于同号正式版）。
 */

/** 拆分版本号：返回数字段与预发布标记 */
function parseVersion(version: string): { nums: number[]; pre: string } {
  const cleaned = (version ?? '').trim().replace(/^v/i, '');
  const [core, ...rest] = cleaned.split('-');
  const nums = core
    .split('.')
    .map((n) => Number.parseInt(n, 10))
    .map((n) => (Number.isFinite(n) ? n : 0));
  return { nums, pre: rest.join('-') };
}

/**
 * 比较两个版本号。
 * @returns a > b 返回 1，a < b 返回 -1，相等返回 0
 */
export function compareVersion(a: string, b: string): number {
  const va = parseVersion(a);
  const vb = parseVersion(b);
  const len = Math.max(va.nums.length, vb.nums.length);
  for (let i = 0; i < len; i += 1) {
    const na = va.nums[i] ?? 0;
    const nb = vb.nums[i] ?? 0;
    if (na !== nb) return na > nb ? 1 : -1;
  }
  // 数字段相同：带预发布标记的版本低于正式版
  if (va.pre === vb.pre) return 0;
  if (!va.pre) return 1;
  if (!vb.pre) return -1;
  return va.pre > vb.pre ? 1 : -1;
}
