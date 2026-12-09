/**
 * Electron 主进程构建后处理
 * 在 dist-electron/ 写入 package.json，将该目录标记为 CommonJS
 * （因为根 package.json 是 "type":"module"，会污染主进程的 .js 文件）
 */
import { writeFileSync, mkdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const distDir = path.resolve(__dirname, '../dist-electron');
const rootPkg = JSON.parse(readFileSync(path.resolve(__dirname, '../package.json'), 'utf-8'));

mkdirSync(distDir, { recursive: true });

const subPackageJson = {
  name: 'wechat-desktop-electron',
  version: rootPkg.version,
  private: true,
  type: 'commonjs',
  main: 'main/index.js',
};

writeFileSync(
  path.join(distDir, 'package.json'),
  JSON.stringify(subPackageJson, null, 2),
  'utf-8',
);

console.log('[postbuild] dist-electron/package.json 已写入 (type=commonjs)');