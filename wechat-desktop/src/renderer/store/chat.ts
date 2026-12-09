import { defineStore } from 'pinia';
import { ElMessage } from 'element-plus';
import type {
  AckPayload, ChatMessagePayload, LocalConversation, LocalMessage, MessageExtra, MsgStatus,
} from '@shared/types';
import { wsClient } from '@/services/websocket/WSClient';
import { v4 as uuidv4 } from 'uuid';
import { useUserStore } from './user';
import { useFriendStore } from './friend';
import { useGroupStore } from './group';
import {
  fetchMessageHistory, fetchMessageWindow, type MessageHistoryItem,
} from '@/api/message';
import { recallMessage as recallMessageApi } from '@/api/message';
import {
  listConversations as fetchServerConversations,
  markConversationRead,
  getUnreadTotal,
} from '@/api/conversation';
import { summarizeMessage } from '@/utils/callMessage';
import { stripHtml } from '@shared/richText';

/** 消息分页大小（本地与远端一致） */
const PAGE_SIZE = 50;

/** 本地隐藏会话列表的持久化键（存于 sync_cursor KV 表） */
const HIDDEN_CONVERSATIONS_KEY = 'ui:hidden_conversations';

/** 去掉 Vue 响应式 Proxy，生成可跨 IPC / WebSocket 的纯 JSON 对象 */
function clonePlain<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

/**
 * 会话排序：置顶优先，其次按最后消息时间倒序。
 */
function compareConversations(a: LocalConversation, b: LocalConversation): number {
  const pa = a.pinned ? 1 : 0;
  const pb = b.pinned ? 1 : 0;
  if (pa !== pb) return pb - pa;
  return (b.lastMsgTime ?? 0) - (a.lastMsgTime ?? 0);
}

/** 系统通知里的消息摘要 */
function describeMessage(msg: LocalMessage): string {
  switch (msg.msgType) {
    case 'CALL':
      return '[通话消息]';
    case 'FILE':
      return '[文件]';
    case 'VIDEO':
      return '[视频]';
    case 'VOICE':
      return '[语音]';
    case 'MOMENT':
      return '[动态]';
    case 'FORWARD':
      return '[聊天记录]';
    default:
      return stripHtml(msg.content ?? '') || '[新消息]';
  }
}

/**
 * 服务端把 extra 以 JSON 字符串透传（数据库存 TEXT），
 * 前端统一解析成对象；历史版本可能直接给对象，两种都兼容。
 */
function parseMessageExtra(raw: unknown): MessageExtra | undefined {
  if (!raw) return undefined;
  if (typeof raw === 'string') {
    try {
      return JSON.parse(raw) as MessageExtra;
    } catch {
      return undefined;
    }
  }
  return raw as MessageExtra;
}

interface ChatState {
  conversations: LocalConversation[];
  activeConversationId: string;
  /** 聊天页面是否处于前台路由（不在聊天页时收到消息不能自动已读） */
  chatViewActive: boolean;
  messages: Record<string, LocalMessage[]>;
  loading: boolean;
  /** 本地检索关键字 */
  searchKeyword: string;
  /** 本地检索结果 */
  searchResults: LocalMessage[];
  /** 检索进行中 */
  searching: boolean;
  /** 各会话正在加载更早消息 */
  loadingMore: Record<string, boolean>;
  /** 各会话是否还有更早的历史（false 表示已到边界） */
  hasMoreHistory: Record<string, boolean>;
  /** 已清空本地记录的会话（清空后不再从服务端回填） */
  clearedConversations: Record<string, boolean>;
  /** 已被用户删除（本地隐藏）的会话，服务端仍存在时不再显示 */
  hiddenConversations: Record<string, boolean>;
}

export const useChatStore = defineStore('chat', {
  state: (): ChatState => ({
    conversations: [],
    activeConversationId: '',
    chatViewActive: false,
    messages: {},
    loading: false,
    searchKeyword: '',
    searchResults: [],
    searching: false,
    loadingMore: {},
    hasMoreHistory: {},
    clearedConversations: {},
    hiddenConversations: {},
  }),
  getters: {
    activeMessages(): LocalMessage[] {
      return this.messages[this.activeConversationId] ?? [];
    },
    activeConversation(): LocalConversation | undefined {
      return this.conversations.find((c) => c.conversationId === this.activeConversationId);
    },
    /** 全部会话的未读总数（用于侧栏菜单角标） */
    totalUnread(): number {
      return this.conversations.reduce((sum, c) => sum + (c.unreadCount || 0), 0);
    },
  },
  actions: {
    /**
     * 加载会话列表。
     *
     * 优先取服务端摘要（含服务端计算的未读数，多端一致）；
     * 服务端不可用时回退到本地 SQLite，保证离线仍可浏览历史会话。
     *
     * 合并规则：服务端摘要优先，但**本地独有的会话必须保留**——
     * 例如从好友列表新开的私聊（服务端此刻还没有会话行），
     * 若直接用服务端列表整体覆盖，刚建好的会话会凭空消失，
     * 表现为「从好友进入聊天后会话列表为空」。
     *
     * 用户在本地"删除会话"后，服务端仍保留该会话，
     * 因此需要用本地隐藏标记过滤，否则下次刷新会复活。
     */
    async loadConversations() {
      let serverList: LocalConversation[] = [];
      let serverAvailable = false;
      try {
        const server = await fetchServerConversations();
        serverAvailable = true;
        serverList = server.map((c) => ({
          conversationId: c.conversationId,
          conversationType: c.conversationType,
          targetId: c.targetId,
          targetName: c.targetName,
          targetAvatar: c.targetAvatar,
          lastMsgContent: c.lastMsgContent,
          lastMsgTime: c.lastMsgTime,
          unreadCount: c.unreadCount ?? 0,
          status: c.status ?? 'ACTIVE',
        }));
      } catch {
        // 服务端不可用：回退本地
        serverAvailable = false;
      }

      let localList: LocalConversation[] = [];
      try {
        localList = await window.wechat.db.listConversations();
      } catch {
        localList = [];
      }

      const merged = new Map<string, LocalConversation>();
      if (serverAvailable) {
        serverList.forEach((c) => merged.set(c.conversationId, c));
      }
      localList.forEach((c) => {
        const exist = merged.get(c.conversationId);
        if (!exist || !serverAvailable) {
          merged.set(c.conversationId, c);
          return;
        }
        // 服务端摘要优先，但置顶标记只存在本地，需要保留
        merged.set(c.conversationId, {
          ...exist,
          pinned: c.pinned,
          targetName: exist.targetName || c.targetName,
          targetAvatar: exist.targetAvatar || c.targetAvatar,
        });
      });

      this.conversations = [...merged.values()]
        .filter((c) => !this.hiddenConversations[c.conversationId])
        .sort(compareConversations);
    },

    /**
     * 置顶 / 取消置顶会话（仅本地状态，置顶标记不随账号同步）
     */
    async togglePin(conversationId: string): Promise<boolean> {
      const conv = this.conversations.find((c) => c.conversationId === conversationId);
      if (!conv) return false;
      const pinned = !conv.pinned;
      await window.wechat.db.upsertConversation({ ...conv, pinned });
      conv.pinned = pinned;
      this.conversations = [...this.conversations].sort(compareConversations);
      return pinned;
    },

    /**
     * 撤回消息：服务端校验发送者与时间窗，撤回后双方均展示占位文案
     */
    async recallMessage(msg: LocalMessage): Promise<void> {
      await recallMessageApi(msg.clientMsgId);
      msg.recalled = true;
      msg.content = '[已撤回]';
      await window.wechat.db.saveMessage(msg);
      this.messages[msg.conversationId] = (this.messages[msg.conversationId] ?? []).map((m) =>
        m.clientMsgId === msg.clientMsgId ? msg : m,
      );
    },

    /** 刷新未读总数（侧栏角标） */
    async refreshUnreadTotal(): Promise<number> {
      try {
        const { unreadTotal } = await getUnreadTotal();
        return unreadTotal;
      } catch {
        return this.totalUnread;
      }
    },

    /** 打开会话：优先从 SQLite 加载消息；进入后清零该会话未读数 */
    async openConversation(conversationId: string) {
      // 会话必须先在列表中可见，否则右侧聊天区取不到会话信息（标题、消息区均为空）
      await this.ensureConversationVisible(conversationId);
      this.activeConversationId = conversationId;
      await this.loadLocalHistory(conversationId);
      await this.clearUnread(conversationId);
    },

    /**
     * 载入本地历史消息，并与内存中的消息合并。
     * <p>
     * 不能因为内存里已有该会话的消息数组就跳过加载：
     * 收到新消息时 receiveMessage 会先建一个空数组再追加新消息，
     * 若此时打开会话而跳过本地库，历史消息就会「消失」（只剩新消息）。
     * 删除会话后再次收到消息的场景正是如此：内存数组被清空过。
     */
    async loadLocalHistory(conversationId: string): Promise<void> {
      const cached = this.messages[conversationId] ?? [];
      const local = await window.wechat.db.getMessages(conversationId, null, PAGE_SIZE);
      if (cached.length === 0) {
        this.messages[conversationId] = local;
        this.hasMoreHistory[conversationId] = true;
        return;
      }
      // 以本地库为准，内存中更新的状态（发送中/已发送/失败）优先
      const merged = new Map<string, LocalMessage>();
      local.forEach((m) => merged.set(m.clientMsgId, m));
      cached.forEach((m) => {
        const exist = merged.get(m.clientMsgId);
        merged.set(m.clientMsgId, exist ? { ...exist, ...m } : m);
      });
      this.messages[conversationId] = [...merged.values()].sort((a, b) => a.sendTime - b.sendTime);
      this.hasMoreHistory[conversationId] = true;
    },

    /**
     * 确保会话在会话列表中可见。
     * - 此前被本地删除（隐藏）的会话：用户主动进入时解除隐藏；
     * - 本地已有但服务端尚未建行的会话：从本地 SQLite 补回列表。
     */
    async ensureConversationVisible(conversationId: string): Promise<void> {
      if (this.conversations.some((c) => c.conversationId === conversationId)) return;
      await this.restoreConversation(conversationId);
      await this.loadConversations();
      if (this.conversations.some((c) => c.conversationId === conversationId)) return;
      const local = await window.wechat.db.listConversations();
      const found = local.find((c) => c.conversationId === conversationId);
      if (found) {
        this.conversations = [found, ...this.conversations];
      }
    },

    /**
     * 解除本地隐藏标记。
     * 两种情况会调用：用户主动进入该会话；或已删除的会话有新消息到达（自动复活）。
     */
    async restoreConversation(conversationId: string): Promise<void> {
      if (!this.hiddenConversations[conversationId]) return;
      delete this.hiddenConversations[conversationId];
      await this.saveHiddenConversations();
    },

    /**
     * 清零指定会话的未读数。
     * 以服务端为准（推进服务端已读水位线），这样多端登录时未读状态一致；
     * 服务端不可用时回退为本地清零。
     */
    async clearUnread(conversationId: string): Promise<void> {
      try {
        const result = await markConversationRead(conversationId);
        // 用服务端返回的最新未读数更新本地会话
        const conv = this.conversations.find((c) => c.conversationId === conversationId);
        if (conv) conv.unreadCount = result.unreadCount ?? 0;
        return;
      } catch {
        // 服务端不可用：回退本地清零
      }
      const conv = this.conversations.find((c) => c.conversationId === conversationId);
      if (!conv || conv.unreadCount === 0) return;
      await this.updateConversationSummary(conversationId, { unreadCount: 0 });
    },

    /**
     * 当前聊天窗口在前台时，把正在查看的会话标记为已读。
     * 仅在窗口获得焦点时推进水位线，最小化/切到后台期间仍保留未读。
     */
    async markActiveConversationRead(): Promise<void> {
      const conversationId = this.activeConversationId;
      if (!conversationId || !this.chatViewActive || !document.hasFocus()) return;
      await this.clearUnread(conversationId);
    },

    /**
     * 确保本地会话表中存在该会话（不存在则创建占位行）
     * 会话列表完全来自本地 SQLite，因此任何要展示/进入的会话都必须先落库
     */
    async ensureConversation(conv: {
      conversationId: string;
      conversationType: 'PRIVATE' | 'GROUP';
      targetId: number;
      targetName: string;
      targetAvatar?: string;
    }): Promise<LocalConversation> {
      await this.loadConversations();
      const existing = this.conversations.find((c) => c.conversationId === conv.conversationId);
      if (existing) {
        // 对方可能换了头像/昵称，同步更新本地会话摘要
        const changed =
          (conv.targetName && existing.targetName !== conv.targetName) ||
          (conv.targetAvatar && existing.targetAvatar !== conv.targetAvatar);
        if (changed) {
          await window.wechat.db.upsertConversation({
            ...existing,
            targetName: conv.targetName || existing.targetName,
            targetAvatar: conv.targetAvatar ?? existing.targetAvatar,
          });
          await this.loadConversations();
        }
        return existing;
      }

      // 用户删除过该会话（本地隐藏），但又有新消息到达：
      // 视为用户重新开始这段对话，解除隐藏并恢复到会话列表，
      // 否则新消息无处可见、会话也无法再进入。
      if (this.hiddenConversations[conv.conversationId]) {
        await this.restoreConversation(conv.conversationId);
      }

      const fresh: LocalConversation = {
        conversationId: conv.conversationId,
        conversationType: conv.conversationType,
        targetId: conv.targetId,
        targetName: conv.targetName,
        targetAvatar: conv.targetAvatar,
        unreadCount: 0,
        status: 'ACTIVE',
      };
      await window.wechat.db.upsertConversation(fresh);
      await this.loadConversations();
      return this.conversations.find((c) => c.conversationId === conv.conversationId) ?? fresh;
    },

    /** 更新会话摘要（保留既有未读数与状态，避免 upsert 覆盖） */
    async updateConversationSummary(
      conversationId: string,
      patch: { lastMsgContent?: string; lastMsgTime?: number; unreadCount?: number },
    ): Promise<void> {
      const conv = this.conversations.find((c) => c.conversationId === conversationId);
      if (!conv) return;
      await window.wechat.db.upsertConversation({
        ...conv,
        lastMsgContent: patch.lastMsgContent ?? conv.lastMsgContent,
        lastMsgTime: patch.lastMsgTime ?? conv.lastMsgTime,
        unreadCount: patch.unreadCount ?? conv.unreadCount,
      });
      await this.loadConversations();
    },

    /**
     * 打开与某好友的私聊会话
     * 会话 id 约定为 private_<好友 userId>，与 receiveMessage / retryMessage 保持一致
     *
     * 用户从好友列表主动进入聊天属于显式操作：若该会话此前被本地删除（隐藏），
     * 此处解除隐藏并恢复到会话列表，避免进入聊天后列表为空、聊天区无内容。
     */
    async openPrivateChat(friend: {
      userId: number;
      nickname: string;
      avatar?: string;
    }): Promise<string> {
      const conversationId = `private_${friend.userId}`;
      await this.restoreConversation(conversationId);
      await this.ensureConversation({
        conversationId,
        conversationType: 'PRIVATE',
        targetId: friend.userId,
        targetName: friend.nickname,
        targetAvatar: friend.avatar,
      });
      await this.openConversation(conversationId);
      return conversationId;
    },

    /**
     * 加载更早消息（滚动到顶部触发）。
     *
     * 需求：聊天框内的消息查询一次取 2 天，滚动继续往前取。
     * 因此优先按「2 天窗口」向服务端请求（锚点 = 当前最旧消息时间），
     * 服务端不可用或窗口为空时回退本地 SQLite 分页，保证离线可读。
     * 返回本次新增的消息条数（0 表示没有更多历史）
     */
    async loadMore(conversationId: string): Promise<number> {
      if (this.loadingMore[conversationId]) return 0;
      this.loadingMore[conversationId] = true;
      try {
        const existing = this.messages[conversationId] ?? [];
        const oldest = existing[0]?.sendTime;
        if (oldest) {
          const addedByWindow = await this.loadRemoteHistory(conversationId, oldest);
          if (addedByWindow > 0) {
            this.hasMoreHistory[conversationId] = true;
            return addedByWindow;
          }
        }
        // 回退：本地 SQLite 分页
        const older = await window.wechat.db.getMessages(conversationId, oldest ?? null, PAGE_SIZE);
        if (older.length > 0) {
          this.messages[conversationId] = [...older, ...existing];
          return older.length;
        }
        this.hasMoreHistory[conversationId] = false;
        return 0;
      } finally {
        this.loadingMore[conversationId] = false;
      }
    },

    /**
     * 从服务端补齐更早的一段（默认 2 天窗口）并落库。
     *
     * @param anchorTime 锚点（当前最旧消息时间），服务端返回 [anchorTime-2天, anchorTime)
     */
    async loadRemoteHistory(conversationId: string, anchorTime?: number): Promise<number> {
      // 用户已明确清空本地记录，不再从服务端回填
      if (this.clearedConversations[conversationId]) return 0;
      const conv = this.conversations.find((c) => c.conversationId === conversationId);
      if (!conv) return 0;
      const existing = this.messages[conversationId] ?? [];
      // 无锚点时退化为「取最新一页」（首次加载）
      let remote: MessageHistoryItem[];
      try {
        if (anchorTime === undefined) {
          let cursor: number | undefined;
          for (const m of existing) {
            if (m.serverMsgId !== undefined) {
              cursor = m.serverMsgId;
              break;
            }
          }
          remote = await fetchMessageHistory({
            conversationType: conv.conversationType,
            targetId: conv.targetId,
            beforeMsgId: cursor,
            limit: PAGE_SIZE,
          });
        } else {
          remote = await fetchMessageWindow({
            conversationType: conv.conversationType,
            targetId: conv.targetId,
            anchorTime,
            spanDays: 2,
            limit: 500,
          });
        }
      } catch {
        return 0;
      }

      const known = new Set(existing.map((m) => m.clientMsgId));
      const fresh = remote.filter((r) => r.clientMsgId && !known.has(r.clientMsgId));
      if (fresh.length === 0) {
        return 0;
      }
      const mapped: LocalMessage[] = fresh.map((r) => ({
        clientMsgId: r.clientMsgId,
        serverMsgId: r.serverMsgId,
        conversationId,
        conversationType: r.conversationType,
        senderId: r.senderId,
        senderNickname: r.senderNickname,
        senderAvatar: r.senderAvatar,
        msgType: r.msgType,
        content: r.content,
        mediaRemoteId: r.mediaInfo?.fileId,
        mediaInfo: r.mediaInfo,
        extra: parseMessageExtra(r.extra),
        status: 'SENT',
        recalled: r.recalled,
        sendTime: r.sendTime,
        createTime: r.sendTime,
      }));
      mapped.sort((a, b) => a.sendTime - b.sendTime);
      // 落库，保证离线时仍可检索与浏览
      for (const m of mapped) {
        await window.wechat.db.saveMessage(m);
      }
      this.messages[conversationId] = [...mapped, ...existing];
      return mapped.length;
    },

    /**
     * 定位指定消息：必要时向前补齐历史，直到目标消息进入当前列表。
     * 返回是否定位成功
     */
    async locateMessage(conversationId: string, clientMsgId: string): Promise<boolean> {
      for (let i = 0; i < 50; i += 1) {
        const list = this.messages[conversationId] ?? [];
        if (list.some((m) => m.clientMsgId === clientMsgId)) return true;
        const added = await this.loadMore(conversationId);
        if (added === 0) return false;
      }
      return false;
    },

    /** 发送消息（文字/表情/文件等） */
    async sendMessage(input: {
      conversationId: string;
      conversationType: 'PRIVATE' | 'GROUP';
      targetId: number;
      msgType: 'TEXT' | 'EMOJI' | 'VOICE' | 'VIDEO' | 'FILE' | 'MOMENT' | 'FORWARD';
      content?: string;
      mediaInfo?: ChatMessagePayload['mediaInfo'];
      /** @提及 / 引用等扩展信息 */
      extra?: MessageExtra;
    }): Promise<LocalMessage> {
      const userStore = useUserStore();
      // 群聊禁发校验：已解散 / 已退群的群不允许发送（与后端 checkSendable 对齐）
      if (input.conversationType === 'GROUP') {
        const conv = this.conversations.find(
          (c) => c.conversationId === input.conversationId,
        );
        if (conv && conv.status !== 'ACTIVE') {
          ElMessage.warning(
            conv.status === 'DISSOLVED' ? '群聊已解散，无法发送消息' : '已退出群聊，无法发送消息',
          );
          throw new Error('群聊当前状态不可发送');
        }
      }
      const clientMsgId = uuidv4();
      const now = Date.now();
      // IPC / WebSocket 只接受可结构化克隆的纯对象；Pinia 里的消息字段是响应式 Proxy，
      // 合并转发时 extra.forwardBundle 里又嵌套了 selectedMessages 的 Proxy，
      // 直接传给 saveMessage 会报 “An object could not be cloned.”。
      const plainExtra = input.extra ? clonePlain(input.extra) : undefined;
      const plainMediaInfo = input.mediaInfo ? clonePlain(input.mediaInfo) : undefined;
      const msg: LocalMessage = {
        clientMsgId,
        conversationId: input.conversationId,
        conversationType: input.conversationType,
        senderId: userStore.userId,
        // 本人消息不落库头像与昵称快照：展示时从当前登录用户信息实时读取
        msgType: input.msgType,
        content: input.content,
        mediaRemoteId: plainMediaInfo?.fileId,
        mediaInfo: plainMediaInfo,
        extra: plainExtra,
        status: 'SENDING',
        sendTime: now,
        createTime: now,
      };

      // 1. 发消息前确认 WebSocket 可用；后端重启或网络抖动时先重连，
      //    避免消息只落到本地后直接标成 FAILED。
      if (!(await wsClient.ensureConnected(8000))) {
        throw new Error('网络连接已断开，正在重连，请稍后重试');
      }

      // 2. 先写本地 SQLite
      try {
        await window.wechat.db.saveMessage(msg);
      } catch (e: unknown) {
        throw new Error(`保存本地消息失败：${e instanceof Error ? e.message : String(e)}`);
      }
      if (!this.messages[input.conversationId]) {
        this.messages[input.conversationId] = [];
      }
      this.messages[input.conversationId].push(msg);

      // 3. 通过 WebSocket 发送；首次失败时重连后再试一次
      const payload: ChatMessagePayload = {
        clientMsgId,
        conversationType: input.conversationType,
        targetId: input.targetId,
        msgType: input.msgType,
        content: input.content,
        mediaInfo: plainMediaInfo,
        extra: plainExtra,
      };
      let ok = wsClient.send('CHAT_MESSAGE', payload);
      if (!ok) {
        if (await wsClient.ensureConnected(8000)) {
          ok = wsClient.send('CHAT_MESSAGE', payload);
        }
      }
      if (!ok) {
        await this.markFailed(clientMsgId);
        throw new Error('消息发送失败：网络连接已断开，请稍后重试');
      }
      // 4. 更新会话摘要：最近一条消息 + 时间
      try {
        await this.updateConversationSummary(input.conversationId, {
          lastMsgContent: summarizeMessage(
            { msgType: input.msgType, content: input.content, senderId: userStore.userId },
            userStore.userId,
          ),
          lastMsgTime: now,
        });
      } catch (e: unknown) {
        throw new Error(`更新会话摘要失败：${e instanceof Error ? e.message : String(e)}`);
      }
      // 5. 正在查看当前会话时，发送自己的消息也视为已读，
      //    清除进入会话前可能残留的未读角标。
      if (input.conversationId === this.activeConversationId && this.chatViewActive && document.hasFocus()) {
        void this.clearUnread(input.conversationId);
      }
      return msg;
    },

    /** 处理 ACK */
    async handleAck(payload: AckPayload) {
      const newStatus: MsgStatus = payload.status === 'SENT' ? 'SENT' : 'FAILED';
      await window.wechat.db.updateMessageStatus(
        payload.clientMsgId, newStatus, payload.serverMsgId,
      );
      // 更新内存
      Object.values(this.messages).forEach((list) => {
        const m = list.find((x) => x.clientMsgId === payload.clientMsgId);
        if (m) {
          m.status = newStatus;
          m.serverMsgId = payload.serverMsgId;
          if (payload.serverTime) m.sendTime = payload.serverTime;
        }
      });
      if (newStatus === 'FAILED' && payload.errorMsg) {
        ElMessage.error(`消息发送失败：${payload.errorMsg}`);
      }
    },

    /** 接收消息（被动接收） */
    async receiveMessage(payload: ChatMessagePayload & {
      serverMsgId: number;
      senderId: number;
      senderNickname?: string;
      senderAvatar?: string;
      sendTime: number;
      recalled?: boolean;
      extra?: MessageExtra;
    }) {
      const userStore = useUserStore();
      const friendStore = useFriendStore();
      // 计算 conversationId
      let conversationId: string;
      if (payload.conversationType === 'PRIVATE') {
        conversationId = payload.senderId === userStore.userId
          ? `private_${payload.targetId}`
          : `private_${payload.senderId}`;
      } else {
        conversationId = `group_${payload.targetId}`;
      }
      const msg: LocalMessage = {
        clientMsgId: payload.clientMsgId,
        serverMsgId: payload.serverMsgId,
        conversationId,
        conversationType: payload.conversationType,
        senderId: payload.senderId,
        senderNickname: payload.senderNickname,
        senderAvatar: payload.senderAvatar,
        msgType: payload.msgType,
        content: payload.content,
        mediaRemoteId: payload.mediaInfo?.fileId,
        mediaInfo: payload.mediaInfo,
        extra: parseMessageExtra(payload.extra),
        status: 'SENT',
        recalled: payload.recalled,
        sendTime: payload.sendTime,
        createTime: Date.now(),
      };
      // 去重：按 clientMsgId 幂等保存
      await window.wechat.db.saveMessage(msg);
      if (!this.messages[conversationId]) {
        this.messages[conversationId] = [];
      }
      const list = this.messages[conversationId];
      const exist = list.find((m) => m.clientMsgId === msg.clientMsgId);
      if (!exist) {
        list.push(msg);
      } else if (msg.recalled) {
        // 撤回更新：替换为撤回后的内容
        Object.assign(exist, msg);
      }
      // 首次收到某好友的消息时，本地还没有会话行，需补建才能在会话列表中打开
      if (payload.conversationType === 'PRIVATE') {
        const peerId = payload.senderId === userStore.userId ? payload.targetId : payload.senderId;
        const peer = friendStore.findFriend(peerId);
        await this.ensureConversation({
          conversationId,
          conversationType: 'PRIVATE',
          targetId: peerId,
          targetName: peer?.nickname ?? payload.senderNickname ?? `用户 ${peerId}`,
          // 消息自带的头头像更新（对方刚改过头像时最准确）
          targetAvatar: payload.senderAvatar ?? peer?.avatar,
        });
      } else {
        // 群消息：被邀请入群时本地还没有会话行，需补建才能在会话列表中打开
        // 会话 id 约定 group_<群id>，与后端广播目标一致
        const group = useGroupStore().groups.find((g) => g.id === payload.targetId);
        await this.ensureConversation({
          conversationId,
          conversationType: 'GROUP',
          targetId: payload.targetId,
          targetName: group?.name ?? `群聊 #${payload.targetId}`,
          targetAvatar: group?.avatar,
        });
      }
      // 更新会话摘要：最近一条消息 + 时间
      // 未读数以服务端为准（服务端按已读水位线计算，多端一致）；
      // 这里只更新摘要，未读数随后由 refreshUnreadTotal 统一刷新。
      await this.updateConversationSummary(conversationId, {
        lastMsgContent: summarizeMessage(msg, userStore.userId),
        lastMsgTime: msg.sendTime,
      });
      await this.refreshUnreadFromServer();
      // 正在看这个会话且窗口在前台：新消息到达即推进已读水位线，
      // 否则只能等用户再点一次会话列表，红点会一直挂在该会话上。
      if (conversationId === this.activeConversationId && this.chatViewActive && document.hasFocus()) {
        await this.clearUnread(conversationId);
      }
      // 系统通知：窗口不在前台、或消息来自其他会话时弹出，点击可唤起桌面端
      this.notifyIncoming(msg, conversationId);
    },

    /**
     * 来消息的系统通知。
     * 仅他人发来的消息提示；当前正在看这个会话时不打扰。
     */
    notifyIncoming(msg: LocalMessage, conversationId: string): void {
      const userStore = useUserStore();
      if (msg.senderId === userStore.userId) return;
      if (msg.recalled) return;
      const watching = this.activeConversationId === conversationId;
      if (watching && document.hasFocus()) return;

      const peerName =
        this.conversations.find((c) => c.conversationId === conversationId)?.targetName
        ?? '新消息';
      const text = describeMessage(msg);
      void window.wechat.notification.show(`${peerName}`, text);
    },

    /** 拉取服务端未读数并同步到本地会话列表 */
    async refreshUnreadFromServer(): Promise<void> {
      try {
        const list = await fetchServerConversations();
        for (const c of list) {
          // 已被用户删除（本地隐藏）的会话不再同步回来
          if (this.hiddenConversations[c.conversationId]) continue;
          const local = this.conversations.find((x) => x.conversationId === c.conversationId);
          if (local) {
            local.unreadCount = c.unreadCount ?? 0;
          } else {
            this.conversations.push({
              conversationId: c.conversationId,
              conversationType: c.conversationType,
              targetId: c.targetId,
              targetName: c.targetName,
              targetAvatar: c.targetAvatar,
              lastMsgContent: c.lastMsgContent,
              lastMsgTime: c.lastMsgTime,
              unreadCount: c.unreadCount ?? 0,
              status: c.status ?? 'ACTIVE',
            });
          }
        }
      } catch {
        // 服务端不可用时保留本地未读数
      }
    },

    /** 重试失败消息（复用 clientMsgId） */
    async retryMessage(msg: LocalMessage) {
      if (!(await wsClient.ensureConnected(8000))) {
        await this.markFailed(msg.clientMsgId);
        throw new Error('网络连接已断开，正在重连，请稍后重试');
      }
      msg.status = 'SENDING';
      await window.wechat.db.updateMessageStatus(msg.clientMsgId, 'SENDING');
      const payload: ChatMessagePayload = {
        clientMsgId: msg.clientMsgId,
        conversationType: msg.conversationType,
        targetId: Number(msg.conversationId.split('_')[1]),
        msgType: msg.msgType,
        content: msg.content,
        mediaInfo: msg.mediaInfo ? clonePlain(msg.mediaInfo) : undefined,
        extra: msg.extra ? clonePlain(msg.extra) : undefined,
      };
      let ok = wsClient.send('CHAT_MESSAGE', payload);
      if (!ok && (await wsClient.ensureConnected(8000))) {
        ok = wsClient.send('CHAT_MESSAGE', payload);
      }
      if (!ok) {
        await this.markFailed(msg.clientMsgId);
        throw new Error('消息重试失败：网络连接已断开，请稍后重试');
      }
    },

    async markFailed(clientMsgId: string) {
      await window.wechat.db.updateMessageStatus(clientMsgId, 'FAILED');
      Object.values(this.messages).forEach((list) => {
        const m = list.find((x) => x.clientMsgId === clientMsgId);
        if (m) m.status = 'FAILED';
      });
    },

    /** 删除单条消息 */
    async deleteMessage(clientMsgId: string) {
      await window.wechat.db.deleteMessage(clientMsgId);
      Object.values(this.messages).forEach((list) => {
        const idx = list.findIndex((m) => m.clientMsgId === clientMsgId);
        if (idx >= 0) list.splice(idx, 1);
      });
      // 已删除的消息不应再出现在检索结果里
      this.searchResults = this.searchResults.filter((m) => m.clientMsgId !== clientMsgId);
    },

    /** 批量删除消息（多选场景） */
    async deleteMessages(clientMsgIds: string[]) {
      if (clientMsgIds.length === 0) return;
      const ids = new Set(clientMsgIds);
      for (const id of clientMsgIds) {
        await window.wechat.db.deleteMessage(id);
      }
      Object.values(this.messages).forEach((list) => {
        for (let i = list.length - 1; i >= 0; i -= 1) {
          if (ids.has(list[i].clientMsgId)) list.splice(i, 1);
        }
      });
      this.searchResults = this.searchResults.filter((m) => !ids.has(m.clientMsgId));
    },

    /** 清空会话（仅本机记录） */
    async clearConversation(conversationId: string) {
      await window.wechat.db.clearConversation(conversationId);
      this.messages[conversationId] = [];
      this.hasMoreHistory[conversationId] = false;
      this.clearedConversations[conversationId] = true;
      // 同步清空会话摘要，列表显示为"暂无消息"
      const conv = this.conversations.find((c) => c.conversationId === conversationId);
      if (conv) {
        await window.wechat.db.upsertConversation({ ...conv, lastMsgContent: '' });
        await this.loadConversations();
      }
      this.searchResults = this.searchResults.filter((m) => m.conversationId !== conversationId);
    },

    /**
     * 删除会话条目（仅本机）
     * 只移除会话列表中的一项，本地消息记录保留；服务端会话不受影响。
     */
    async deleteConversation(conversationId: string) {
      await window.wechat.db.deleteConversation(conversationId);
      this.conversations = this.conversations.filter((c) => c.conversationId !== conversationId);
      // 记录隐藏标记：服务端仍保留该会话，刷新列表时需过滤掉
      this.hiddenConversations[conversationId] = true;
      await this.saveHiddenConversations();
      // 若删除的正是当前会话，清空当前选中并复位已读水位线
      if (this.activeConversationId === conversationId) {
        this.activeConversationId = '';
        this.messages[conversationId] = [];
        this.hasMoreHistory[conversationId] = false;
        // 服务端已读水位线复位：下次进入该会话时重新计算未读
        try {
          await markConversationRead(conversationId);
        } catch {
          // 服务端不可用时忽略
        }
      }
      this.searchResults = this.searchResults.filter((m) => m.conversationId !== conversationId);
    },

    /** 读取本地隐藏的会话列表 */
    async loadHiddenConversations(): Promise<void> {
      try {
        const raw = await window.wechat.db.getCursor(HIDDEN_CONVERSATIONS_KEY);
        if (!raw) return;
        const ids = JSON.parse(raw) as string[];
        for (const id of ids) {
          this.hiddenConversations[id] = true;
        }
      } catch {
        // 读取失败忽略
      }
    },

    /** 持久化本地隐藏的会话列表 */
    async saveHiddenConversations(): Promise<void> {
      try {
        await window.wechat.db.setCursor(
          HIDDEN_CONVERSATIONS_KEY,
          JSON.stringify(Object.keys(this.hiddenConversations)),
        );
      } catch {
        // 写入失败忽略
      }
    },

    /**
     * 本地搜索（纯本地 SQLite 全文检索，不依赖服务端）。
     * 检索期间若关键字被新的检索覆盖，旧结果直接丢弃，避免展示过期数据。
     */
    async search(keyword: string): Promise<LocalMessage[]> {
      const kw = keyword.trim();
      if (!kw) {
        this.clearSearch();
        return [];
      }
      this.searching = true;
      this.searchKeyword = kw;
      try {
        const results = await window.wechat.db.searchMessages(kw);
        if (this.searchKeyword !== kw) return [];
        this.searchResults = results;
        return results;
      } finally {
        if (this.searchKeyword === kw) this.searching = false;
      }
    },

    /** 清空检索状态 */
    clearSearch() {
      this.searchKeyword = '';
      this.searchResults = [];
      this.searching = false;
    },
  },
});