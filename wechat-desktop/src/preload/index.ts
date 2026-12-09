import { contextBridge, ipcRenderer } from 'electron';
import type { LocalConversation, LocalMessage } from '../shared/types';

/**
 * Preload 脚本：以白名单方式暴露 IPC 能力给渲染进程
 * 渲染进程无 Node 集成，所有本地能力必须经过此桥接
 */
const api = {
  // ---- 本地数据库 ----
  db: {
    init: (userId: number): Promise<void> => ipcRenderer.invoke('db:init', userId),
    close: (): Promise<void> => ipcRenderer.invoke('db:close'),
    saveMessage: (msg: LocalMessage): Promise<void> =>
      ipcRenderer.invoke('db:saveMessage', msg),
    getMessages: (
      conversationId: string,
      beforeTime: number | null,
      limit: number,
    ): Promise<LocalMessage[]> =>
      ipcRenderer.invoke('db:getMessages', conversationId, beforeTime, limit),
    searchMessages: (keyword: string): Promise<LocalMessage[]> =>
      ipcRenderer.invoke('db:searchMessages', keyword),
    deleteMessage: (clientMsgId: string): Promise<void> =>
      ipcRenderer.invoke('db:deleteMessage', clientMsgId),
    clearConversation: (conversationId: string): Promise<void> =>
      ipcRenderer.invoke('db:clearConversation', conversationId),
    /** 删除会话条目（保留本地消息记录） */
    deleteConversation: (conversationId: string): Promise<void> =>
      ipcRenderer.invoke('db:deleteConversation', conversationId),
    updateMessageStatus: (
      clientMsgId: string,
      status: string,
      serverMsgId?: number,
    ): Promise<void> =>
      ipcRenderer.invoke('db:updateMessageStatus', clientMsgId, status, serverMsgId),
    upsertConversation: (conv: LocalConversation): Promise<void> =>
      ipcRenderer.invoke('db:upsertConversation', conv),
    listConversations: (): Promise<LocalConversation[]> =>
      ipcRenderer.invoke('db:listConversations'),
    getCursor: (key: string): Promise<string | null> =>
      ipcRenderer.invoke('db:getCursor', key),
    setCursor: (key: string, value: string): Promise<void> =>
      ipcRenderer.invoke('db:setCursor', key, value),
  },

  // ---- 文件 ----
  file: {
    select: (options?: {
      filters?: { name: string; extensions: string[] }[];
      multi?: boolean;
    }): Promise<string[]> => ipcRenderer.invoke('file:select', options),
    save: (defaultName: string): Promise<string | null> =>
      ipcRenderer.invoke('file:save', defaultName),
    open: (filePath: string): Promise<void> => ipcRenderer.invoke('file:open', filePath),
    readAsBase64: (filePath: string): Promise<string> =>
      ipcRenderer.invoke('file:readAsBase64', filePath),
    stat: (
      filePath: string,
    ): Promise<{ size: number; isFile: boolean; mtime: number }> =>
      ipcRenderer.invoke('file:stat', filePath),
  },

  // ---- 系统通知 ----
  notification: {
    show: (title: string, body: string): Promise<void> =>
      ipcRenderer.invoke('notification:show', title, body),
  },

  // ---- 外部链接 ----
  shell: {
    /** 用系统默认浏览器打开 http(s) 链接 */
    openExternal: (url: string): Promise<boolean> =>
      ipcRenderer.invoke('shell:openExternal', url),
  },

  // ---- 应用 ----
  app: {
    getPath: (name: 'userData' | 'temp' | 'downloads'): Promise<string> =>
      ipcRenderer.invoke('app:getPath', name),
    /** 当前客户端版本号（打包后即安装包版本） */
    getVersion: (): Promise<string> => ipcRenderer.invoke('app:getVersion'),
    /** 下载远程文件（如安装包）到系统默认下载目录 */
    download: (url: string, fileName?: string): Promise<void> =>
      ipcRenderer.invoke('app:download', url, fileName),
  },

  // ---- 窗口外观 ----
  window: {
    /** 同步系统标题栏控制按钮的配色（仅 Windows 生效） */
    setTitleBarOverlay: (options: {
      color?: string;
      symbolColor?: string;
    }): Promise<void> => ipcRenderer.invoke('window:setTitleBarOverlay', options),
  },
};

export type PreloadApi = typeof api;

contextBridge.exposeInMainWorld('wechat', api);