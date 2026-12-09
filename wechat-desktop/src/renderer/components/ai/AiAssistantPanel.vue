<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import {
  CircleCheck, CircleClose, Clock, Close, Delete, MagicStick, Plus, Position, Promotion,
  VideoPause, Warning,
} from '@element-plus/icons-vue';
import { useAiStore } from '@/store/ai';
import { useChatStore } from '@/store/chat';
import { useFriendStore } from '@/store/friend';
import type { AiConversation, AiNavigate } from '@/api/ai';
import { showDangerConfirm } from '@/utils/dialog';

const ai = useAiStore();
const chatStore = useChatStore();
const friendStore = useFriendStore();
const router = useRouter();

const input = ref('');
const listRef = ref<HTMLDivElement>();
const showHistory = ref(false);

const quickQuestions = [
  '我有多少好友和未读消息？',
  '搜一下聊天记录里的「会议」',
  '打开云盘页面',
  '帮我给好友发消息：晚上八点开会',
];

const lastMessage = computed(() => ai.messages[ai.messages.length - 1]);

/** 消息变化时滚到底部（合并到一帧，避免流式增量触发过多重排） */
let scrollFrame = 0;
function scheduleScroll(): void {
  if (scrollFrame) return;
  scrollFrame = requestAnimationFrame(() => {
    scrollFrame = 0;
    void nextTick(scrollBottom);
  });
}

function scrollBottom(): void {
  const el = listRef.value;
  if (el) el.scrollTop = el.scrollHeight;
}

watch(
  () => [
    ai.messages.length,
    ai.sending,
    lastMessage.value ? lastMessage.value.content.length : 0,
    lastMessage.value ? lastMessage.value.trace.length : 0,
  ],
  scheduleScroll,
);

function onKeydown(e: KeyboardEvent): void {
  if (e.key !== 'Enter' || e.shiftKey || e.isComposing) return;
  e.preventDefault();
  void send();
}

function ask(question: string): void {
  input.value = question;
  void send();
}

async function send(): Promise<void> {
  const text = input.value.trim();
  if (!text || ai.sending) return;
  input.value = '';
  showHistory.value = false;
  await ai.send(text, {
    onNavigate: (nav) => {
      void handleNavigate(nav);
    },
    onRefresh: (domains) => {
      void handleRefresh(domains);
    },
  });
  scrollBottom();
}

/** AI 触发的页面跳转：路由页面 / 聊天窗口 */
async function handleNavigate(nav: AiNavigate): Promise<void> {
  if (nav.kind === 'route' && nav.name) {
    await router.push({ name: nav.name });
    return;
  }
  if (nav.kind !== 'chat' || !nav.targetId) return;
  try {
    if (nav.conversationType === 'PRIVATE') {
      await chatStore.openPrivateChat({
        userId: nav.targetId,
        nickname: nav.title || `用户 ${nav.targetId}`,
        avatar: nav.avatar || undefined,
      });
    } else {
      const conversationId = `group_${nav.targetId}`;
      await chatStore.ensureConversation({
        conversationId,
        conversationType: 'GROUP',
        targetId: nav.targetId,
        targetName: nav.title || `群聊 #${nav.targetId}`,
        targetAvatar: nav.avatar || undefined,
      });
      await chatStore.openConversation(conversationId);
    }
    await router.push({ name: 'Chat' });
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '打开聊天窗口失败');
  }
}

/** AI 执行写操作后刷新对应数据域，让用户能看到页面变化 */
async function handleRefresh(domains: string[]): Promise<void> {
  if (domains.includes('friends')) {
    await friendStore.refresh().catch(() => {
      // 刷新失败保留旧数据
    });
  }
  if (domains.includes('chat')) {
    await chatStore.loadConversations().catch(() => {
      // 会话列表刷新失败不影响对话
    });
    const conversationId = chatStore.activeConversationId;
    if (conversationId) {
      await chatStore.loadRemoteHistory(conversationId, Date.now());
    }
  }
}

function newChat(): void {
  ai.newConversation();
  showHistory.value = false;
  input.value = '';
  void nextTick(() => {
    const el = document.querySelector('.ai-input textarea');
    (el as HTMLTextAreaElement | null)?.focus();
  });
}

async function openHistory(): Promise<void> {
  showHistory.value = !showHistory.value;
  if (!showHistory.value) return;
  try {
    await ai.loadConversations();
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '加载历史对话失败');
  }
}

async function openConv(id: number): Promise<void> {
  try {
    await ai.openConversation(id);
    showHistory.value = false;
    await nextTick();
    scrollBottom();
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '加载会话失败');
  }
}

async function delConv(conv: AiConversation): Promise<void> {
  const ok = await showDangerConfirm('删除对话', `确定删除对话「${conv.title}」吗？删除后不可恢复。`);
  if (!ok) return;
  try {
    await ai.removeConversation(conv.id);
    ElMessage.success('已删除');
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '删除失败');
  }
}

function fmtDate(value?: string): string {
  return value ? value.slice(0, 16).replace('T', ' ') : '';
}

function escapeHtml(text: string): string {
  return text.replace(/[&<>"']/g, (c) => ({
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;',
  }[c] as string));
}

/** 极简 Markdown：**加粗** 与 `代码`，其余按纯文本渲染 */
function format(text: string): string {
  let html = escapeHtml(text);
  html = html.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
  html = html.replace(/`([^`]+)`/g, '<code>$1</code>');
  return html;
}
</script>

<template>
  <aside class="ai-dock" :class="{ open: ai.open }">
    <section class="ai-panel">
      <header class="ai-head">
        <div class="ai-brand">
          <div class="ai-logo">
            <el-icon :size="18"><MagicStick /></el-icon>
          </div>
          <div class="ai-brand-text">
            <div class="ai-name">AI 助手</div>
            <div class="ai-sub">聊天记录 · 好友群聊 · 页面操作</div>
          </div>
        </div>
        <div class="ai-head-actions">
          <div class="ai-tool-group" role="toolbar" aria-label="对话工具">
            <button type="button" class="ai-tool-btn" title="新建对话" @click="newChat">
              <el-icon :size="15"><Plus /></el-icon>
            </button>
            <button
              type="button"
              class="ai-tool-btn"
              :class="{ active: showHistory }"
              title="历史对话"
              @click="openHistory"
            >
              <el-icon :size="15"><Clock /></el-icon>
            </button>
          </div>
          <button type="button" class="ai-close-btn" title="收起助手" @click="ai.togglePanel(false)">
            <el-icon :size="14"><Close /></el-icon>
          </button>
        </div>
      </header>

      <!-- 历史会话 -->
      <div v-if="showHistory" class="ai-history">
        <div class="ai-section-title">历史对话</div>
        <div v-if="!ai.conversations.length" class="ai-empty">暂无历史对话</div>
        <div
          v-for="c in ai.conversations"
          :key="c.id"
          class="ai-history-item"
          :class="{ active: c.id === ai.conversationId }"
          @click="openConv(c.id)"
        >
          <div class="ai-history-main">
            <div class="ai-history-title">{{ c.title }}</div>
            <div class="ai-history-time">{{ fmtDate(c.updatedAt) }}</div>
          </div>
          <button type="button" class="ai-history-del" title="删除" @click.stop="delConv(c)">
            <el-icon :size="14"><Delete /></el-icon>
          </button>
        </div>
      </div>

      <!-- 对话 -->
      <template v-else>
        <div ref="listRef" class="ai-messages">
          <div v-if="!ai.messages.length" class="ai-welcome">
            <div class="ai-welcome-icon">
              <el-icon :size="30"><MagicStick /></el-icon>
            </div>
            <div class="ai-welcome-title">你好，我是 AI 助手</div>
            <p class="ai-welcome-desc">可以帮你查聊天记录、找好友与群聊、打开页面、代发消息。试试这样问：</p>
            <div class="ai-quick">
              <button v-for="q in quickQuestions" :key="q" type="button" @click="ask(q)">
                {{ q }}
              </button>
            </div>
            <div v-if="ai.status && !ai.available" class="ai-noconfig">
              <el-icon :size="14"><Warning /></el-icon>
              <span>
                {{ ai.status.configured ? 'AI 助手已停用' : '服务端尚未配置大模型' }}
              </span>
              <span class="ai-noconfig-tip">
                请在服务端 application.yml 的 wechat.ai 下填写 base-url、api-key、model
              </span>
            </div>
          </div>

          <div v-for="(m, i) in ai.messages" :key="i" class="ai-msg" :class="m.role">
            <div v-if="m.role === 'assistant'" class="ai-avatar">
              <el-icon :size="15"><MagicStick /></el-icon>
            </div>
            <div class="ai-bubble-wrap">
              <div v-if="m.role === 'user'" class="ai-bubble user-bubble">{{ m.content }}</div>
              <div v-else class="ai-bubble" :class="{ error: m.error }">
                <template v-if="m.content">
                  <span v-html="format(m.content)" />
                  <span v-if="m.streaming" class="ai-cursor">▍</span>
                </template>
                <span v-else-if="m.streaming" class="ai-dots"><i /><i /><i /></span>
              </div>
              <div v-if="m.trace.length" class="ai-trace">
                <span
                  v-for="(t, j) in m.trace"
                  :key="j"
                  class="ai-trace-item"
                  :class="{ bad: !t.ok }"
                >
                  <el-icon :size="12">
                    <component :is="t.ok ? CircleCheck : CircleClose" />
                  </el-icon>
                  <b>{{ t.title }}</b>
                  <template v-if="t.summary"> · {{ t.summary }}</template>
                </span>
              </div>
              <div v-if="m.navigate.length" class="ai-nav">
                <el-button
                  v-for="(n, j) in m.navigate"
                  :key="j"
                  size="small"
                  type="primary"
                  plain
                  @click="handleNavigate(n)"
                >
                  <el-icon :size="13"><Position /></el-icon>
                  {{ n.kind === 'chat' ? `打开 ${n.title || '聊天'}` : `前往 ${n.title || '页面'}` }}
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <footer class="ai-input">
          <el-input
            v-model="input"
            type="textarea"
            :autosize="{ minRows: 1, maxRows: 4 }"
            resize="none"
            placeholder="问我：最近聊了什么？帮我打开云盘…（Enter 发送，Shift+Enter 换行）"
            @keydown="onKeydown"
          />
          <el-button
            v-if="ai.sending"
            type="danger"
            circle
            class="send-btn"
            title="停止生成"
            @click="ai.stop()"
          >
            <el-icon :size="15"><VideoPause /></el-icon>
          </el-button>
          <el-button
            v-else
            type="primary"
            circle
            class="send-btn"
            :disabled="!input.trim()"
            @click="send"
          >
            <el-icon :size="17"><Promotion /></el-icon>
          </el-button>
        </footer>
      </template>
    </section>
  </aside>
</template>

<style scoped lang="scss">
/* 右侧停靠栏：作为布局的弹性子项，展开时挤压主内容而非遮挡，方便观察 AI 操作页面的效果 */
.ai-dock {
  /* 随窗口收缩：宽屏保持 420px，窄窗口最低 300px，避免把聊天区挤成一条竖线 */
  --ai-dock-width: clamp(300px, 31vw, 420px);
  flex: 0 0 auto;
  width: 0;
  height: 100%;
  overflow: hidden;
  transition: width var(--duration-normal, 0.3s) var(--ease-standard, ease);

  &.open {
    width: var(--ai-dock-width);
  }
}

.ai-panel {
  width: var(--ai-dock-width);
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--bg-surface);
  border-left: var(--border-width) solid var(--border-color);
  color: var(--text-primary);
}

.ai-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  border-bottom: var(--border-width) solid var(--border-color);
  flex-shrink: 0;
}

.ai-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ai-logo {
  width: 34px;
  height: 34px;
  border-radius: var(--radius-md);
  flex-shrink: 0;
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  display: flex;
  align-items: center;
  justify-content: center;
}

.ai-name {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.3;
}

.ai-sub {
  font-size: 11px;
  color: var(--text-tertiary);
  margin-top: 1px;
}

.ai-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.ai-tool-group {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: var(--radius-md);
  background: var(--bg-hover);
  border: var(--border-width) solid var(--border-color-light);
}

.ai-tool-btn,
.ai-close-btn {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
  border: none;
  background: transparent;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
    color: var(--accent-primary);
  }
}

.ai-tool-btn.active {
  background: var(--bg-surface);
  color: var(--accent-primary);
  box-shadow: var(--shadow-xs);
}

.ai-close-btn:hover {
  background: var(--danger-soft);
  color: var(--danger-color);
}

.ai-section-title {
  font-size: 13px;
  font-weight: 600;
  padding: 14px 16px 8px;
}

/* 历史会话 */
.ai-history {
  flex: 1;
  overflow-y: auto;
  padding: 0 8px 14px;
}

.ai-history-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px;
  border-radius: var(--radius-sm);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }

  &.active {
    background: var(--accent-primary-soft);
  }
}

.ai-history-main {
  flex: 1;
  min-width: 0;
}

.ai-history-title {
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ai-history-time {
  font-size: 11px;
  color: var(--text-tertiary);
  margin-top: 2px;
}

.ai-history-del {
  width: 26px;
  height: 26px;
  border-radius: var(--radius-sm);
  border: none;
  background: transparent;
  color: var(--text-tertiary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  opacity: 0;
  cursor: pointer;
  transition: opacity var(--duration-fast) var(--ease-standard);

  &:hover {
    color: var(--danger-color);
    background: var(--bg-hover);
  }
}

.ai-history-item:hover .ai-history-del {
  opacity: 1;
}

.ai-empty {
  padding: 30px 16px;
  text-align: center;
  font-size: 13px;
  color: var(--text-tertiary);
}

/* 消息区 */
.ai-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ai-welcome {
  text-align: center;
  padding: 26px 6px 10px;
}

.ai-welcome-icon {
  width: 62px;
  height: 62px;
  margin: 0 auto 14px;
  border-radius: var(--radius-xl);
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  display: flex;
  align-items: center;
  justify-content: center;
}

.ai-welcome-title {
  font-size: 16px;
  font-weight: 600;
}

.ai-welcome-desc {
  font-size: 12.5px;
  color: var(--text-secondary);
  line-height: 1.7;
  margin: 8px 0 16px;
}

.ai-quick {
  display: flex;
  flex-direction: column;
  gap: 8px;

  button {
    text-align: left;
    font-size: 13px;
    color: var(--text-secondary);
    padding: 10px 14px;
    border-radius: var(--radius-sm);
    background: var(--bg-hover);
    border: var(--border-width) solid var(--border-color);
    cursor: pointer;
    transition:
      border-color var(--duration-fast) var(--ease-standard),
      color var(--duration-fast) var(--ease-standard);

    &:hover {
      border-color: var(--accent-primary);
      color: var(--accent-primary);
    }
  }
}

.ai-noconfig {
  margin-top: 18px;
  padding: 10px 14px;
  border-radius: var(--radius-sm);
  background: var(--warning-soft);
  border: var(--border-width) solid var(--warning-color);
  font-size: 12.5px;
  color: var(--text-secondary);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.ai-noconfig-tip {
  font-size: 11.5px;
  color: var(--text-tertiary);
  line-height: 1.6;
}

.ai-msg {
  display: flex;
  gap: 8px;
  align-items: flex-start;

  &.user {
    justify-content: flex-end;
  }
}

.ai-avatar {
  width: 28px;
  height: 28px;
  border-radius: var(--radius-md);
  flex-shrink: 0;
  background: var(--accent-primary-soft);
  color: var(--accent-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-top: 2px;
}

.ai-bubble-wrap {
  max-width: 84%;
  min-width: 0;
}

.ai-bubble {
  padding: 10px 13px;
  border-radius: var(--radius-lg);
  background: var(--bg-hover);
  font-size: 13.5px;
  line-height: 1.75;
  word-break: break-word;
  white-space: pre-wrap;
  border: var(--border-width) solid var(--border-color-light);

  :deep(strong) {
    font-weight: 700;
  }

  :deep(code) {
    font-size: 12.5px;
    padding: 1px 5px;
    border-radius: var(--radius-sm);
    background: var(--accent-primary-soft);
    color: var(--accent-primary);
  }

  &.error {
    border-color: var(--danger-color);
    color: var(--danger-color);
    background: var(--danger-soft);
  }
}

.user-bubble {
  background: var(--accent-primary);
  color: var(--accent-on-primary);
  border: none;
  border-bottom-right-radius: var(--radius-sm);
}

.ai-trace {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin-top: 7px;
}

.ai-trace-item {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  font-size: 11.5px;
  color: var(--text-tertiary);
  line-height: 1.5;
  padding: 4px 8px;
  border-radius: var(--radius-sm);
  background: var(--bg-hover);

  b {
    color: var(--text-secondary);
    font-weight: 600;
  }

  .el-icon {
    color: var(--success-color);
    margin-top: 2px;
    flex-shrink: 0;
  }

  &.bad .el-icon {
    color: var(--danger-color);
  }
}

.ai-nav {
  display: flex;
  gap: 8px;
  margin-top: 8px;
  flex-wrap: wrap;
}

.ai-cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 3px;
  background: var(--accent-primary);
  vertical-align: text-bottom;
  animation: aiBlink 1s steps(2, start) infinite;
}

@keyframes aiBlink {
  0%,
  49% {
    opacity: 1;
  }
  50%,
  100% {
    opacity: 0;
  }
}

.ai-dots {
  display: inline-flex;
  gap: 4px;
  padding: 4px 0;

  i {
    width: 6px;
    height: 6px;
    border-radius: var(--radius-full);
    background: var(--text-tertiary);
    animation: aiDot 1.2s infinite ease-in-out;

    &:nth-child(2) {
      animation-delay: 0.15s;
    }

    &:nth-child(3) {
      animation-delay: 0.3s;
    }
  }
}

@keyframes aiDot {
  0%,
  60%,
  100% {
    opacity: 0.3;
    transform: translateY(0);
  }
  30% {
    opacity: 1;
    transform: translateY(-4px);
  }
}

/* 输入区 */
.ai-input {
  flex-shrink: 0;
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 12px 14px 14px;
  border-top: var(--border-width) solid var(--border-color);

  :deep(.el-textarea__inner) {
    border-radius: var(--radius-sm);
    padding: 9px 12px;
    font-size: 13.5px;
    line-height: 1.5;
    min-height: 38px !important;
  }
}

.send-btn {
  flex-shrink: 0;
  width: 38px;
  height: 38px;
}
</style>
