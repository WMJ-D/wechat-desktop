/**
 * Electron 启动包装器
 * 解决：用户/系统级 ELECTRON_RUN_AS_NODE 环境变量会被子进程继承，
 * 即使 cross-env 设为空字符串，Electron C++ 层仍判定为"已设置"，
 * 导致主进程进入 Node.js 兼容模式（process.type=undefined、require('electron') 返回路径字符串）。
 *
 * 本脚本在 spawn Electron 前**真正删除**该环境变量。
 */
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const projectRoot = path.resolve(__dirname, '..');

// 关键：彻底删除（而不是设为空字符串）
delete process.env.ELECTRON_RUN_AS_NODE;
process.env.NODE_ENV = process.env.NODE_ENV || 'development';

const electronBin = path.join(
  projectRoot,
  'node_modules',
  'electron',
  'dist',
  process.platform === 'win32' ? 'electron.exe' : 'electron',
);

const child = spawn(electronBin, ['.'], {
  cwd: projectRoot,
  stdio: 'inherit',
  env: process.env,
});

child.on('exit', (code, signal) => {
  if (signal) {
    process.kill(process.pid, signal);
  } else {
    process.exit(code ?? 0);
  }
});