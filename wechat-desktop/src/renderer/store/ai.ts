import { defineStore } from 'pinia';
import {
  deleteAiConversation,
  getAiConversation,
  getAiStatus,
  listAiConversations,
  streamAiChat,
  type AiConversation,
  type AiNavigate,
  type AiStatus,
  type AiToolTrace,
} from '@/api/ai';

/** 面板内的消息视图 */
export interface AiUiMessage {
  role: 'user' | 'assistant';
  content: string;
  error?: boolean;
  streaming?: boolean;
  /** 工具执行轨迹 */
  trace: AiToolTrace[];
  /** 页面跳转指令 */
  navigate: AiNavigate[];
}

/** 对话过程中的外部回调：跳转页面、刷新数据域 */
export interface AiSendHooks {
  onNavigate?: (nav: AiNavigate) => void;
  onRefresh?: (domains: string[]) => void;
}

interface AiState {
  /** 面板是否展开 */
  open: boolean;
  /** 是否正在生成 */
  sending: boolean;
  /** 服务端 AI 配置状态 */
  status: AiStatus | null;
  conversations: AiConversation[];
  /** 当前会话ID；null 表示新对话 */
  conversationId: number | null;
  messages: AiUiMessage[];
  abortController: AbortController | null;
}

export const useAiStore = defineStore('ai', {
  state: (): AiState => ({
    open: false,
    sending: false,
    status: null,
    conversations: [],
    conversationId: null,
    messages: [],
    abortController: null,
  }),
  getters: {
    /** AI 是否可用（服务端已启用且配置完整） */
    available: (s) => !!s.status?.available,
  },
  actions: {
    /** 展开 / 收起面板；首次展开时拉取状态 */
    togglePanel(value?: boolean): void {
      this.open = value === undefined ? !this.open : !!value;
      if (this.open && !this.status) {
        void this.loadStatus();
      }
    },

    async loadStatus(): Promise<void> {
      try {
        this.status = await getAiStatus();
      } catch {
        // 服务端不可用时保留旧状态
      }
    },

    async loadConversations(): Promise<void> {
      this.conversations = await listAiConversations();
    },

    async openConversation(id: number): Promise<void> {
      const detail = await getAiConversation(id);
      this.conversationId = id;
      this.messages = detail.messages.map((m) => ({
        role: m.role,
        content: m.content ?? '',
        trace: m.meta?.trace ?? [],
        navigate: m.meta?.navigate ?? [],
      }));
    },

    newConversation(): void {
      this.conversationId = null;
      this.messages = [];
    },

    async removeConversation(id: number): Promise<void> {
      await deleteAiConversation(id);
      if (this.conversationId === id) {
        this.newConversation();
      }
      await this.loadConversations();
    },

    /** 发送提问并消费流式回复 */
    async send(text: string, hooks: AiSendHooks = {}): Promise<void> {
      const content = String(text ?? '').trim();
      if (!content || this.sending) return;

      this.messages.push({ role: 'user', content, trace: [], navigate: [] });
      this.messages.push({
        role: 'assistant',
        content: '',
        streaming: true,
        trace: [],
        navigate: [],
      });
      const msg = this.messages[this.messages.length - 1];
      const controller = new AbortController();
      this.abortController = controller;
      this.sending = true;
      let completed = false;

      try {
        await streamAiChat(
          { message: content, conversationId: this.conversationId },
          {
            onMeta: (conversationId) => {
              this.conversationId = conversationId;
            },
            onDelta: (delta) => {
              msg.content += delta;
            },
            onTool: (tool) => {
              if (!msg.trace.some((t) => t.name === tool.name && t.summary === tool.summary)) {
                msg.trace.push(tool);
              }
            },
            onNavigate: (nav) => {
              if (!msg.navigate.some((n) => isSameNavigate(n, nav))) {
                msg.navigate.push(nav);
              }
              hooks.onNavigate?.(nav);
            },
            onDone: (payload) => {
              completed = true;
              if (payload.reply) msg.content = payload.reply;
              if (Array.isArray(payload.trace)) msg.trace = payload.trace;
              if (Array.isArray(payload.navigate)) msg.navigate = payload.navigate;
              if (Array.isArray(payload.refresh) && payload.refresh.length > 0) {
                hooks.onRefresh?.(payload.refresh);
              }
            },
            onError: (message) => {
              msg.error = true;
              msg.content = message;
            },
          },
          controller.signal,
        );
      } catch (e: unknown) {
        if (e instanceof DOMException && e.name === 'AbortError') {
          msg.content += msg.content ? '\n\n（已停止生成）' : '（已停止生成）';
        } else {
          msg.error = true;
          msg.content =
            msg.content || (e instanceof Error ? e.message : '网络异常，请稍后重试');
        }
      } finally {
        msg.streaming = false;
        this.sending = false;
        this.abortController = null;
        if (completed) {
          void this.loadConversations().catch(() => {
            // 会话列表刷新失败不影响当前对话
          });
        }
      }
    },

    /** 停止生成 */
    stop(): void {
      this.abortController?.abort();
    },
  },
});

/** 跳转指令去重：同类型同目标视为同一条 */
function isSameNavigate(a: AiNavigate, b: AiNavigate): boolean {
  if (a.kind !== b.kind) return false;
  if (a.kind === 'route') return a.name === b.name;
  return a.conversationType === b.conversationType && a.targetId === b.targetId;
}
