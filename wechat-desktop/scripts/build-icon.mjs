/**
 * 生成应用图标（离线，不依赖外部素材）
 *
 * 产出：
 *   build/icon.ico —— 多尺寸（16~256），供 electron-builder 嵌入 exe
 *   build/icon.png —— 512×512，供窗口 icon 使用
 *
 * 运行：npx electron scripts/build-icon.mjs
 */
import { app, BrowserWindow, nativeImage } from 'electron';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(__dirname, '..');
const outDir = path.join(root, 'build');

/** 图标源：圆角方形渐变底 + 白色对话气泡 + 三个点 */
const SVG = `
<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 1024 1024">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#6366f1"/>
      <stop offset="1" stop-color="#8b5cf6"/>
    </linearGradient>
    <linearGradient id="sheen" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#ffffff" stop-opacity="0.28"/>
      <stop offset="0.55" stop-color="#ffffff" stop-opacity="0"/>
    </linearGradient>
    <filter id="shadow" x="-20%" y="-20%" width="140%" height="140%">
      <feDropShadow dx="0" dy="18" stdDeviation="22" flood-color="#312e81" flood-opacity="0.28"/>
    </filter>
  </defs>

  <rect width="1024" height="1024" rx="228" fill="url(#bg)"/>
  <rect width="1024" height="1024" rx="228" fill="url(#sheen)"/>

  <g filter="url(#shadow)">
    <rect x="228" y="286" width="568" height="368" rx="104" fill="#ffffff"/>
    <path d="M372 636 L372 806 L506 646 Z" fill="#ffffff"/>
  </g>

  <circle cx="376" cy="470" r="44" fill="#6366f1"/>
  <circle cx="512" cy="470" r="44" fill="#8b5cf6"/>
  <circle cx="648" cy="470" r="44" fill="#6366f1"/>
</svg>`;

const ICO_SIZES = [16, 24, 32, 48, 64, 128, 256];

function pageHtml(size) {
  return `<!doctype html><html><head><meta charset="utf-8"><style>
    html,body{margin:0;padding:0;background:transparent;overflow:hidden}
    svg{display:block;width:${size}px;height:${size}px}
  </style></head><body>${SVG}</body></html>`;
}

/**
 * 渲染 1024×1024 并截图为 PNG。
 * 一次渲染即可：后续尺寸用 nativeImage.resize 缩放，避免多次开窗导致加载失败。
 */
async function captureMaster() {
  const size = 1024;
  const htmlFile = path.join(os.tmpdir(), `wechat-icon-${process.pid}.html`);
  fs.writeFileSync(htmlFile, pageHtml(size), 'utf8');

  const win = new BrowserWindow({
    width: size,
    height: size,
    show: false,
    frame: false,
    transparent: true,
    useContentSize: true,
    backgroundColor: '#00000000',
    webPreferences: { backgroundThrottling: false },
  });
  await win.loadFile(htmlFile);
  // 等待一帧绘制完成
  await new Promise((r) => setTimeout(r, 500));
  const image = await win.webContents.capturePage();
  const png = image.toPNG();
  win.destroy();
  fs.unlinkSync(htmlFile);
  if (png.length < 1000) {
    throw new Error('渲染失败（空白图片）');
  }
  return png;
}

/** 打包多尺寸 ICO（PNG 负载，Windows Vista+ 支持） */
function buildIco(entries) {
  const header = Buffer.alloc(6);
  header.writeUInt16LE(0, 0);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(entries.length, 4);

  const dir = Buffer.alloc(16 * entries.length);
  let offset = 6 + dir.length;
  entries.forEach((entry, i) => {
    const o = i * 16;
    dir[o] = entry.size >= 256 ? 0 : entry.size;
    dir[o + 1] = entry.size >= 256 ? 0 : entry.size;
    dir[o + 2] = 0;
    dir[o + 3] = 0;
    dir.writeUInt16LE(1, o + 4);
    dir.writeUInt16LE(32, o + 6);
    dir.writeUInt32LE(entry.png.length, o + 8);
    dir.writeUInt32LE(offset, o + 12);
    offset += entry.png.length;
  });

  return Buffer.concat([header, dir, ...entries.map((e) => e.png)]);
}

async function main() {
  fs.mkdirSync(outDir, { recursive: true });

  const master = await captureMaster();
  console.log(`  主图 1024×1024 -> ${master.length} 字节`);

  const masterImage = nativeImage.createFromBuffer(master);
  const entries = [];
  for (const size of ICO_SIZES) {
    const resized = size === 1024 ? masterImage : masterImage.resize({ width: size, height: size, quality: 'best' });
    const png = resized.toPNG();
    entries.push({ size, png });
    console.log(`  ${size}×${size} -> ${png.length} 字节`);
  }

  fs.writeFileSync(path.join(outDir, 'icon.ico'), buildIco(entries));

  const png512 = masterImage.resize({ width: 512, height: 512, quality: 'best' }).toPNG();
  fs.writeFileSync(path.join(outDir, 'icon.png'), png512);

  console.log(`已生成 ${path.join(outDir, 'icon.ico')}`);
  console.log(`已生成 ${path.join(outDir, 'icon.png')}`);
}

app.whenReady().then(async () => {
  try {
    await main();
  } catch (e) {
    console.error('生成图标失败:', e);
    process.exitCode = 1;
  } finally {
    app.quit();
  }
});
