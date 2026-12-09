import { app, BrowserWindow, ipcMain, dialog, shell, Notification, Menu, net } from 'electron';
import path from 'node:path';
import fs from 'node:fs';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { localDb } from './database';
import type { LocalConversation, LocalMessage } from '../shared/types';

const isDev = process.env.NODE_ENV === 'development';
let mainWindow: BrowserWindow | null = null;

/** 自绘标题条高度（需与 renderer/App.vue 的 .app-titlebar 保持一致） */
const TITLE_BAR_HEIGHT = 36;
/** 标题栏覆盖层初始配色 = 默认主题（新拟态）的画布色，避免启动瞬间闪白 */
const TITLE_BAR_COLOR = '#e8ecf3';
const TITLE_BAR_SYMBOL_COLOR = '#6b7484';
/** 标题栏覆盖层只接受 #rgb / #rrggbb 字面颜色 */
const HEX_COLOR = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i;

// 多开调试：WECHAT_USER_DATA_DIR 指定独立的用户数据目录，
// 使第二个实例拥有独立的 localStorage（登录态）与 SQLite 库，便于双账号互测。
const customUserDataDir = process.env.WECHAT_USER_DATA_DIR;
if (customUserDataDir) {
  app.setPath('userData', path.resolve(customUserDataDir));
}

function createWindow(): void {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 960,
    minHeight: 600,
    title: 'WeChat IM',
    // 窗口图标（打包版由 exe 资源提供图标时同样生效）
    icon: path.join(__dirname, '../../build/icon.png'),
    // 首帧底色与默认主题一致，避免加载完成前透出白底
    backgroundColor: TITLE_BAR_COLOR,
    // Windows：隐藏系统标题栏，由渲染进程自绘标题条（整条可拖拽移动窗口）；
    // 最小化/最大化/关闭仍由系统绘制，通过 titleBarOverlay 跟随主题配色。
    ...(process.platform === 'win32'
      ? {
          titleBarStyle: 'hidden' as const,
          titleBarOverlay: {
            color: TITLE_BAR_COLOR,
            symbolColor: TITLE_BAR_SYMBOL_COLOR,
            height: TITLE_BAR_HEIGHT,
          },
        }
      : {}),
    webPreferences: {
      preload: path.join(__dirname, '../preload/index.js'),
      contextIsolation: true, // 强制上下文隔离
      nodeIntegration: false, // 关闭渲染进程 Node 集成
      sandbox: false, // preload 需要访问 Node API 通过 IPC
      webSecurity: true,
    },
  });

  if (isDev) {
    void mainWindow.loadURL('http://127.0.0.1:5174');
    // 不自动打开 DevTools：detach 模式会独立开窗并抢焦点，遮挡应用主窗口。
    // 需要调试时按 Ctrl+Shift+I，或设置 WECHAT_OPEN_DEVTOOLS=1 恢复自动打开。
    if (process.env.WECHAT_OPEN_DEVTOOLS === '1') {
      mainWindow.webContents.openDevTools({ mode: 'detach' });
    }
    // 菜单栏已移除，刷新与开发者工具改用快捷键
    mainWindow.webContents.on('before-input-event', (event, input) => {
      if (input.type !== 'keyDown') return;
      const key = input.key.toLowerCase();
      if (input.control && input.shift && key === 'i') {
        event.preventDefault();
        mainWindow?.webContents.toggleDevTools();
      } else if (input.control && key === 'r') {
        event.preventDefault();
        mainWindow?.webContents.reload();
      }
    });
  } else {
    void mainWindow.loadFile(path.join(__dirname, '../../dist/index.html'));
  }

  mainWindow.on('focus', () => {
    // 用户回到窗口后立即停止任务栏闪烁
    mainWindow?.flashFrame(false);
  });

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

// ============================================================
//  IPC 注册
// ============================================================
function registerIpc(): void {
  // ---- 本地数据库 ----
  ipcMain.handle('db:init', (_e, userId: number) => localDb.init(userId));
  ipcMain.handle('db:close', () => localDb.close());
  ipcMain.handle('db:saveMessage', (_e, msg: LocalMessage) => localDb.saveMessage(msg));
  ipcMain.handle(
    'db:getMessages',
    (_e, conversationId: string, beforeTime: number | null, limit: number) =>
      localDb.getMessages(conversationId, beforeTime, limit),
  );
  ipcMain.handle('db:searchMessages', (_e, keyword: string) => localDb.searchMessages(keyword));
  ipcMain.handle('db:deleteMessage', (_e, clientMsgId: string) =>
    localDb.deleteMessage(clientMsgId),
  );
  ipcMain.handle('db:clearConversation', (_e, conversationId: string) =>
    localDb.clearConversation(conversationId),
  );
  ipcMain.handle('db:deleteConversation', (_e, conversationId: string) =>
    localDb.deleteConversation(conversationId),
  );
  ipcMain.handle(
    'db:updateMessageStatus',
    (_e, clientMsgId: string, status: string, serverMsgId?: number) =>
      localDb.updateMessageStatus(clientMsgId, status, serverMsgId),
  );
  ipcMain.handle('db:upsertConversation', (_e, conv: LocalConversation) =>
    localDb.upsertConversation(conv),
  );
  ipcMain.handle('db:listConversations', () => localDb.listConversations());
  ipcMain.handle('db:getCursor', (_e, key: string) => localDb.getCursor(key));
  ipcMain.handle('db:setCursor', (_e, key: string, value: string) =>
    localDb.setCursor(key, value),
  );

  // ---- 文件选择/保存 ----
  ipcMain.handle(
    'file:select',
    async (_e, options?: { filters?: Electron.FileFilter[]; multi?: boolean }) => {
      if (!mainWindow) return [];
      const result = await dialog.showOpenDialog(mainWindow, {
        properties: options?.multi ? ['openFile', 'multiSelections'] : ['openFile'],
        filters: options?.filters ?? [{ name: '所有文件', extensions: ['*'] }],
      });
      return result.canceled ? [] : result.filePaths;
    },
  );

  ipcMain.handle('file:save', async (_e, defaultName: string) => {
    if (!mainWindow) return null;
    const result = await dialog.showSaveDialog(mainWindow, { defaultPath: defaultName });
    return result.canceled ? null : result.filePath;
  });

  ipcMain.handle('file:open', async (_e, filePath: string) => {
    await shell.openPath(filePath);
  });

  /**
   * 用系统默认浏览器打开外部链接（翻译 / 搜一搜等消息操作）。
   * 只放行 http(s)，避免渲染进程通过该通道打开本地文件或自定义协议。
   */
  ipcMain.handle('shell:openExternal', async (_e, url: string) => {
    if (typeof url !== 'string' || !/^https?:\/\//i.test(url)) {
      return false;
    }
    await shell.openExternal(url);
    return true;
  });

  ipcMain.handle('file:readAsBase64', async (_e, filePath: string) => {
    const buf = await fs.promises.readFile(filePath);
    return buf.toString('base64');
  });

  ipcMain.handle('file:stat', async (_e, filePath: string) => {
    const stat = await fs.promises.stat(filePath);
    return {
      size: stat.size,
      isFile: stat.isFile(),
      mtime: stat.mtimeMs,
    };
  });

  // ---- 系统通知 ----
  ipcMain.handle('notification:show', (_e, title: string, body: string) => {
    // 来消息时闪烁任务栏图标，提醒用户切回应用；
    // 窗口已经在前台时不闪，避免干扰正常聊天。
    flashTaskbarForAttention();
    if (!Notification.isSupported()) return;
    const notification = new Notification({ title, body });
    // 点击通知：唤起并聚焦桌面端窗口
    notification.on('click', () => {
      focusMainWindow();
      mainWindow?.flashFrame(false);
    });
    notification.show();
  });

  // ---- 应用信息 ----
  ipcMain.handle('app:getPath', (_e, name: 'userData' | 'temp' | 'downloads') =>
    app.getPath(name),
  );

  // ---- 当前客户端版本（版本更新探针比较用）----
  ipcMain.handle('app:getVersion', () => app.getVersion());

  // ---- 窗口外观：系统标题栏控制按钮跟随主题配色（仅 Windows 生效）----
  ipcMain.handle(
    'window:setTitleBarOverlay',
    (_e, options?: { color?: string; symbolColor?: string }) => {
      if (!mainWindow || process.platform !== 'win32') return;
      const next: { color?: string; symbolColor?: string } = {};
      if (options?.color && HEX_COLOR.test(options.color)) next.color = options.color;
      if (options?.symbolColor && HEX_COLOR.test(options.symbolColor)) {
        next.symbolColor = options.symbolColor;
      }
      if (Object.keys(next).length === 0) return;
      try {
        mainWindow.setTitleBarOverlay(next);
      } catch (err) {
        console.warn('更新标题栏配色失败', err);
      }
    },
  );

  // ---- 下载远程文件（版本更新安装包）----
  ipcMain.handle('app:download', async (_e, url: string, fileName?: string) => {
    if (typeof url !== 'string' || !/^https?:\/\//i.test(url)) {
      throw new Error('下载地址非法');
    }
    const dir = app.getPath('downloads');
    await fs.promises.mkdir(dir, { recursive: true });
    // 文件名只取最后一段，避免路径穿越
    const last = url.split('/').pop() ?? '';
    const raw = (fileName || (last ? decodeURIComponent(last) : '') || 'download').trim();
    const safe = raw.replace(/[\\/:*?"<>|]/g, '_').slice(0, 120) || 'download';
    const target = path.join(dir, safe);

    // 由主进程直接下载并落盘：浏览器下载器不保证沿用服务端文件名
    const response = await net.fetch(url);
    if (!response.ok || !response.body) {
      throw new Error(`下载失败（HTTP ${response.status}）`);
    }
    await pipeline(
      Readable.fromWeb(response.body as Parameters<typeof Readable.fromWeb>[0]),
      fs.createWriteStream(target),
    );
    shell.showItemInFolder(target);
  });
}

/**
 * 来消息时闪烁任务栏图标（Windows 任务栏按钮）。
 * 仅当窗口不在前台或已最小化时触发；窗口在前台说明用户已经能看到消息。
 */
function flashTaskbarForAttention(): void {
  if (process.platform !== 'win32') return;
  const win = mainWindow ?? BrowserWindow.getAllWindows()[0];
  if (!win || win.isDestroyed()) return;
  if (win.isFocused() && !win.isMinimized()) return;
  win.flashFrame(true);
}

/**
 * 唤起并聚焦主窗口（系统通知点击、再次启动等场景）
 */
function focusMainWindow(): void {
  const win = mainWindow ?? BrowserWindow.getAllWindows()[0];
  if (!win) {
    app.emit('activate');
    return;
  }
  if (win.isMinimized()) win.restore();
  if (!win.isVisible()) win.show();
  win.focus();
}

// ============================================================
//  生命周期
// ============================================================
void app.whenReady().then(() => {
  // 移除 Electron 默认菜单栏（File/Edit/View/Window/Help），
  // 避免默认英文菜单占用标题栏；开发快捷键由 before-input-event 接管。
  Menu.setApplicationMenu(null);
  // Windows 通知需要 AppUserModelID 才能正确归属到本应用
  app.setAppUserModelId('com.zhibo.wechat');
  registerIpc();
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createWindow();
    }
  });
});

app.on('window-all-closed', () => {
  localDb.close();
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

app.on('before-quit', () => {
  localDb.close();
});