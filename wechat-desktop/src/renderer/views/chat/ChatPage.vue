<script setup lang="ts">
import { useRouter } from 'vue-router';
import { nextTick, onMounted, onBeforeUnmount, onActivated, onDeactivated, ref, computed, watch } from 'vue';
import { useChatStore } from '@/store/chat';
import { useFriendStore } from '@/store/friend';
import { useUserStore } from '@/store/user';
import { ElMessage } from 'element-plus';
import type { InputInstance } from 'element-plus';
import {
  Promotion, Refresh, Loading, Delete, Plus, Top, Setting, ChatLineSquare,
  CopyDocument, ZoomIn, Sort, Search, Star, Timer, ChatDotRound, Download,
  CircleCheck, Share, Close, User,
} from '@element-plus/icons-vue';
import { messageDispatcher } from '@/services/websocket/MessageDispatcher';
import { uploadMediaDirect } from '@/api/media';
import { saveFromChat } from '@/api/cloud';
import { forwardMessage } from '@/api/message';
import type { UserCard } from '@/api/user';
import { groupSettings, type GroupMemberInfo, type GroupSettings } from '@/api/group';
import { showDangerConfirm } from '@/utils/dialog';
import { guessMimeType } from '@/utils/mime';
import { hasRichMarkup, sanitizeHtml } from '@/utils/richText';
import ChatSearchPanel from '@/components/chat/ChatSearchPanel.vue';
import ChatContextMenu from '@/components/chat/ChatContextMenu.vue';
import type { ContextMenuItem } from '@/components/chat/contextMenuTypes';
import MessageMedia from '@/components/chat/MessageMedia.vue';
import CallMessage from '@/components/chat/CallMessage.vue';
import NewChatDialog from '@/components/chat/NewChatDialog.vue';
import ChatComposer from '@/components/chat/ChatComposer.vue';
import MessageMultiBar from '@/components/chat/MessageMultiBar.vue';
import GroupSettingsDrawer from '@/components/chat/GroupSettingsDrawer.vue';
import ChatRecordsDialog from '@/components/chat/ChatRecordsDialog.vue';
import ForwardDialog from '@/components/chat/ForwardDialog.vue';
import ForwardBundleCard from '@/components/chat/ForwardBundleCard.vue';
import ForwardBundleDialog from '@/components/chat/ForwardBundleDialog.vue';
import FavoritesDialog from '@/components/chat/FavoritesDialog.vue';
import UserProfileCardDialog from '@/components/user/UserProfileCardDialog.vue';
import MomentDetailDialog from '@/components/moment/MomentDetailDialog.vue';
import MomentShareCard from '@/components/chat/MomentShareCard.vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import CallLauncher from '@/components/call/CallLauncher.vue';
import type { ForwardBundle, FriendInfo, LocalConversation, LocalMessage } from '@shared/types';

const chatStore = useChatStore();
const friendStore = useFriendStore();
const userStore = useUserStore();
const inputText = ref('');
const messageListRef = ref<HTMLDivElement>();
/** 输入框实例：表情插入需要拿原生 textarea 的光标位置 */
const inputRef = ref<InputInstance>();
/** 表情面板是否展开 */
const emojiVisible = ref(false);

/** 媒体上传状态 */
const uploading = ref(false);
const uploadProgress = ref(0);
const uploadName = ref('');

/** 搜索结果定位高亮的消息 */
const highlightMsgId = ref('');

/** 右键菜单 */
const menuVisible = ref(false);
/** 发起会话弹窗 */
const newChatVisible = ref(false);
const menuPos = ref({ x: 0, y: 0 });
const menuItems = ref<ContextMenuItem[]>([]);
const menuMessage = ref<LocalMessage | null>(null);
const menuConversationId = ref('');

/** 单个媒体文件大小上限，与服务端 max-size-mb 保持一致 */
const MAX_FILE_SIZE = 100 * 1024 * 1024;

// ============================================================
//  新增面板状态
// ============================================================

/** 群设置抽屉 */
const groupSettingsVisible = ref(false);
/** 当前群的设置与成员（用于 @ 选择器与发言者名称） */
const currentGroupSettings = ref<GroupSettings | null>(null);
/** 聊天记录窗口 */
const recordsVisible = ref(false);
/** 转发弹窗 */
const forwardVisible = ref(false);
const forwardMode = ref<'each' | 'merge'>('each');
/** 合并转发详情弹窗 */
const forwardBundleVisible = ref(false);
const activeForwardBundle = ref<ForwardBundle | null>(null);
/** 放大阅读 */
const zoomVisible = ref(false);
const zoomText = ref('');
const zoomHtml = ref('');
/** 收藏夹 */
const favoritesVisible = ref(false);
/** 提醒弹窗 */
const remindVisible = ref(false);
const remindTarget = ref<LocalMessage | null>(null);
const remindOption = ref<'10m' | '1h' | 'tomorrow'>('1h');
/** 引用回复 */
const quoteMsg = ref<LocalMessage | null>(null);
/** 多选模式 */
const multiMode = ref(false);
const selectedIds = ref<string[]>([]);
/** 用户资料卡（点头像/昵称先展示资料，再进动态页） */
const profileCardVisible = ref(false);
const profileCardUserId = ref<number | null>(null);
/** 聊天中点击动态卡片打开的详情弹窗 */
const momentDetailVisible = ref(false);
const momentDetailId = ref<number | null>(null);
const router = useRouter();

/** 提醒定时器（组件卸载时清理） */
const remindTimers: number[] = [];

/** 当前会话是否群聊 */
const isGroupConv = computed(() => activeConv.value?.conversationType === 'GROUP');

/** 群成员（@ 候选） */
const groupMembers = computed<GroupMemberInfo[]>(
  () => currentGroupSettings.value?.members ?? [],
);

/** @ 候选人：群内其他人，名称按「群昵称 > 备注 > 昵称」 */
const mentionCandidates = computed(() =>
  groupMembers.value
    .filter((m) => m.userId !== userStore.userId)
    .map((m) => ({
      userId: m.userId,
      name: m.groupNickname || m.remark || m.nickname || `用户 ${m.userId}`,
      avatar: m.avatar,
    })),
);

const selectedMessages = computed(() =>
  chatStore.activeMessages.filter((m) => selectedIds.value.includes(m.clientMsgId)),
);

const canSaveSelected = computed(() =>
  selectedMessages.value.some((m) => m.serverMsgId !== undefined && !!m.mediaInfo?.fileId),
);

onMounted(async () => {
  chatStore.chatViewActive = true;
  messageDispatcher.init();
  // 先读取本地隐藏的会话，再加载列表，避免被删会话复活
  await chatStore.loadHiddenConversations();
  await chatStore.loadConversations();
  await friendStore.refresh();
  // 会话列表就绪后再补一次群资料（首屏可能直接落在群聊上）
  await syncGroupSettings();
  document.addEventListener('click', onDocumentClick, true);
  window.addEventListener('focus', onWindowFocus);
  // 首屏若已有当前会话，窗口在前台时应立即清掉历史角标
  void chatStore.markActiveConversationRead();
});

onBeforeUnmount(() => {
  chatStore.chatViewActive = false;
  document.removeEventListener('click', onDocumentClick, true);
  window.removeEventListener('focus', onWindowFocus);
  remindTimers.forEach((t) => window.clearTimeout(t));
});

// 路由缓存（keep-alive）场景：离开聊天页时关闭自动已读，回来后恢复
onActivated(() => {
  chatStore.chatViewActive = true;
  void chatStore.markActiveConversationRead();
});

onDeactivated(() => {
  chatStore.chatViewActive = false;
});

// 切换会话：退出多选、清空引用、加载群成员
watch(
  () => chatStore.activeConversationId,
  () => {
    exitMultiMode();
    quoteMsg.value = null;
    void syncGroupSettings();
  },
);

/** 按当前会话刷新群资料（群聊才有，失败静默） */
async function syncGroupSettings(): Promise<void> {
  currentGroupSettings.value = null;
  const conv = chatStore.conversations.find(
    (c) => c.conversationId === chatStore.activeConversationId,
  );
  if (conv?.conversationType !== 'GROUP') return;
  try {
    currentGroupSettings.value = await groupSettings(conv.targetId);
  } catch {
    // 群设置加载失败不影响聊天
  }
}

/**
 * 点击面板外部时收起表情面板。
 * 用捕获阶段监听，且放过表情按钮与面板本身，
 * 否则按钮的 mousedown 会先让输入框失焦、面板被收起，表情就点不到了。
 */
function onDocumentClick(e: MouseEvent): void {
  if (!emojiVisible.value) return;
  const target = e.target as HTMLElement | null;
  if (target?.closest('.emoji-picker') || target?.closest('.emoji-btn')) return;
  emojiVisible.value = false;
}

/** 窗口重新获得焦点：当前正在查看的会话立即标记为已读 */
function onWindowFocus(): void {
  void chatStore.markActiveConversationRead();
}

// ============================================================
//  表情选择
// ============================================================

/** 把选中的表情插入到输入框光标处 */
function onPickEmoji(emoji: string): void {
  const ta = inputRef.value?.textarea;
  if (!ta) {
    inputText.value += emoji;
    return;
  }
  const start = ta.selectionStart ?? inputText.value.length;
  const end = ta.selectionEnd ?? start;
  inputText.value = inputText.value.slice(0, start) + emoji + inputText.value.slice(end);
  nextTick(() => {
    ta.focus();
    const pos = start + emoji.length;
    ta.setSelectionRange(pos, pos);
  });
}

const activeMessages = computed(() => chatStore.activeMessages);
const activeConv = computed(() => chatStore.activeConversation);

/**
 * 会话显示名：单聊优先展示好友备注，并保留昵称作为补充。
 * 例如：演示账号（DemoUser）、liusiqi（刘思琪）。
 */
function conversationBaseName(c: LocalConversation): string {
  if (c.conversationType === 'PRIVATE') {
    const friend = friendStore.findFriend(c.targetId);
    if (friend) return friend.remark?.trim() || friend.nickname?.trim() || c.targetName;
  }
  return c.targetName;
}

function conversationNickname(c: LocalConversation): string {
  if (c.conversationType !== 'PRIVATE') return '';
  const friend = friendStore.findFriend(c.targetId);
  const remark = friend?.remark?.trim() ?? '';
  const nickname = friend?.nickname?.trim() ?? '';
  return remark && nickname && remark !== nickname ? nickname : '';
}

const activeDisplayName = computed(() => (activeConv.value ? conversationBaseName(activeConv.value) : ''));
const activeNickname = computed(() => (activeConv.value ? conversationNickname(activeConv.value) : ''));

/**
 * 消息发送者头像。
 * 优先读好友列表里的当前头像（真实用户信息），其次群成员资料、消息历史头像，
 * 最后回退到会话对方头像（私聊场景）。
 */
function avatarOf(msg: LocalMessage): string | undefined {
  if (msg.senderId === userStore.userId) {
    return userStore.user?.avatar;
  }
  const friend = friendStore.findFriend(msg.senderId);
  if (friend?.avatar) return friend.avatar;
  const member = groupMembers.value.find((m) => m.userId === msg.senderId);
  if (member?.avatar) return member.avatar;
  if (msg.senderAvatar) return msg.senderAvatar;
  if (activeConv.value?.conversationType === 'PRIVATE'
      && activeConv.value.targetId === msg.senderId) {
    return activeConv.value.targetAvatar;
  }
  return undefined;
}

/**
 * 消息发送者名称。
 * 历史消息自带的是发送当时的昵称（改名后仍是旧名，与会话标题不一致），
 * 因此优先好友备注/昵称，其次群昵称，最后回退历史昵称。
 * 自己的消息不展示名称（列表右侧本就是本人）。
 */
function senderNameOf(msg: LocalMessage): string {
  if (msg.senderId === userStore.userId) return '';
  const friend = friendStore.findFriend(msg.senderId);
  if (friend?.remark) return friend.remark;
  const member = groupMembers.value.find((m) => m.userId === msg.senderId);
  if (member?.groupNickname) return member.groupNickname;
  if (friend?.nickname) return friend.nickname;
  if (member?.remark) return member.remark;
  if (member?.nickname) return member.nickname;
  if (activeConv.value?.conversationType === 'PRIVATE'
      && activeConv.value.targetId === msg.senderId) {
    return activeConv.value.targetName;
  }
  return msg.senderNickname || '?';
}

/**
 * 会话对方是否在线。
 * 仅单聊展示在线状态（群聊没有单一对方）；离线等状态一律不显示标记。
 */
function isPeerOnline(c: LocalConversation): boolean {
  if (c.conversationType !== 'PRIVATE') return false;
  return !!friendStore.findFriend(c.targetId)?.online;
}

function formatTime(ts: number): string {
  const d = new Date(ts);
  const now = new Date();
  const sameDay = d.toDateString() === now.toDateString();
  if (sameDay) {
    return d.toTimeString().slice(0, 5);
  }
  return `${d.getMonth() + 1}-${d.getDate()} ${d.toTimeString().slice(0, 5)}`;
}

function renderContent(msg: LocalMessage): string {
  switch (msg.msgType) {
    case 'TEXT':
    case 'EMOJI':
      return msg.content ?? '';
    case 'VOICE':
      return `[语音 ${msg.mediaInfo?.duration ?? 0}″]`;
    case 'CALL':
      // 通话消息由 CallMessage 组件渲染，此处仅为兜底
      return msg.content ?? '';
    default:
      return msg.content ?? '';
  }
}

/**
 * 富文本内容（已清洗）用于气泡渲染。
 * 纯文本消息返回 null，按普通文字渲染。
 */
function richHtmlOf(msg: LocalMessage): string | null {
  if (msg.msgType !== 'TEXT' && msg.msgType !== 'EMOJI') return null;
  const content = msg.content ?? '';
  if (!content) return null;
  if (!hasRichMarkup(content)) return null;
  return sanitizeHtml(content);
}

/** HTML 转义（@ 高亮前先转义，避免消息内容注入） */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

/**
 * @ 提及高亮：把正文里的「@昵称」包成高亮标签。
 * 只在消息带有 mentions 时生效，避免误伤普通文本。
 */
function mentionHtmlOf(msg: LocalMessage): string | null {
  const mentions = msg.extra?.mentions ?? [];
  if (mentions.length === 0) return null;
  if (msg.msgType !== 'TEXT' && msg.msgType !== 'EMOJI') return null;
  const content = msg.content ?? '';
  if (!content) return null;
  let html = escapeHtml(content);
  for (const uid of mentions) {
    const member = groupMembers.value.find((m) => m.userId === uid);
    const name = member?.groupNickname || member?.remark || member?.nickname;
    if (!name) continue;
    const token = `@${escapeHtml(name)}`;
    html = html.split(token).join(`<span class="at-mention">${token}</span>`);
  }
  return html;
}

/** 是否有人 @ 我 */
function isMentionedMe(msg: LocalMessage): boolean {
  return (msg.extra?.mentions ?? []).includes(userStore.userId);
}

/** 文件/视频消息交由媒体组件渲染 */
function isMediaMsg(msg: LocalMessage): boolean {
  return msg.msgType === 'FILE' || msg.msgType === 'VIDEO' || msg.msgType === 'VOICE' || msg.msgType === 'EMOJI';
}

/** 通话记录使用独立卡片，不套用普通气泡底色 */
function isCardMsg(msg: LocalMessage): boolean {
  return msg.msgType === 'CALL' || msg.msgType === 'MOMENT' || msg.msgType === 'FORWARD'
    || forwardBundleOf(msg) !== null || isVisualMedia(msg);
}

/**
 * 媒体消息附带的文字说明。
 * 消息内容与文件名相同表示没有附加说明（此时内容就是文件名）。
 */
function captionOf(msg: LocalMessage): string {
  if (!isMediaMsg(msg)) return '';
  const fileName = msg.mediaInfo?.fileName ?? '';
  if (!msg.content || msg.content === fileName) return '';
  return msg.content;
}

function isVisualMedia(msg: LocalMessage): boolean {
  if (msg.msgType === 'VIDEO' || msg.msgType === 'EMOJI') return true;
  if (msg.msgType !== 'FILE') return false;
  const name = (msg.mediaInfo?.fileName ?? msg.content ?? '').toLowerCase();
  const mime = (msg.mediaInfo?.mimeType ?? '').toLowerCase();
  return mime.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp|svg)$/.test(name);
}

function scrollToBottom(): void {
  window.setTimeout(() => {
    if (messageListRef.value) {
      messageListRef.value.scrollTop = messageListRef.value.scrollHeight;
    }
  }, 50);
}

/** 富文本输入框 */
const composerRef = ref<{ send: () => void; clear: () => void; focus: () => void }>();

/**
 * 发送消息：富文本内容 + 待发送附件。
 * 附件由输入框统一收集（粘贴 / 选择文件都只是进入待发送区，不立即发出）。
 */
async function onComposerSend(payload: {
  html: string;
  text: string;
  files: File[];
  mentions: number[];
}): Promise<void> {
  const conv = activeConv.value;
  if (!conv) {
    ElMessage.warning('请先选择会话');
    return;
  }
  if (payload.text.length > 5000) {
    ElMessage.warning('消息长度不能超过 5000 字');
    return;
  }
  const extra = buildExtra(payload.mentions);
  quoteMsg.value = null;
  if (payload.files.length === 0) {
    if (!payload.text) return;
    await chatStore.sendMessage({
      conversationId: conv.conversationId,
      conversationType: conv.conversationType,
      targetId: conv.targetId,
      msgType: 'TEXT',
      content: payload.html,
      extra,
    });
    scrollToBottom();
    return;
  }
  // 有附件：第一个附件带上文字说明（图文同发），其余附件单独发送
  for (let i = 0; i < payload.files.length; i += 1) {
    await sendAttachment(payload.files[i], i === 0 ? payload.text : '', i === 0 ? extra : undefined);
  }
}

/** 组装扩展信息：@ 提及 + 引用 */
function buildExtra(mentions: number[]): LocalMessage['extra'] {
  const extra: NonNullable<LocalMessage['extra']> = {};
  if (mentions.length > 0) extra.mentions = mentions;
  const q = quoteMsg.value;
  if (q) {
    extra.quote = {
      clientMsgId: q.clientMsgId,
      serverMsgId: q.serverMsgId,
      sender: q.senderId === userStore.userId ? '我' : senderNameOf(q) || '对方',
      text: (q.content ?? '').slice(0, 200),
    };
  }
  return Object.keys(extra).length > 0 ? extra : undefined;
}

/** 上传并发送一个附件（可带文字说明） */
async function sendAttachment(
  file: File,
  caption: string,
  extra?: LocalMessage['extra'],
): Promise<void> {
  const conv = activeConv.value;
  if (!conv) return;
  if (file.size === 0) {
    ElMessage.warning(`${file.name} 是空文件，无法发送`);
    return;
  }
  if (file.size > MAX_FILE_SIZE) {
    ElMessage.warning(`${file.name} 超过 100 MB 上限，无法发送`);
    return;
  }
  const fileName = file.name || 'file';
  const mimeType = file.type || guessMimeType(fileName);
  const isVideo = mimeType.startsWith('video/');
  uploading.value = true;
  uploadProgress.value = 0;
  uploadName.value = fileName;
  try {
    const result = await uploadMediaDirect(file, 1, fileName, (pct) => {
      uploadProgress.value = pct;
    });
    await chatStore.sendMessage({
      conversationId: conv.conversationId,
      conversationType: conv.conversationType,
      targetId: conv.targetId,
      msgType: isVideo ? 'VIDEO' : 'FILE',
      content: caption || fileName,
      mediaInfo: {
        fileId: result.fileId,
        fileName,
        fileSize: file.size,
        mimeType,
      },
      extra,
    });
    ElMessage.success(`${fileName} 已发送`);
    scrollToBottom();
  } catch (e: unknown) {
    reportError(e, '文件发送失败');
  } finally {
    uploading.value = false;
    uploadProgress.value = 0;
    uploadName.value = '';
  }
}

/** 点击「发送」按钮 */
function onSend(): void {
  if (multiMode.value) return;
  composerRef.value?.send();
}

async function onRetry(msg: LocalMessage): Promise<void> {
  try {
    await chatStore.retryMessage(msg);
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '消息重试失败');
  }
}

async function onOpenConversation(conversationId: string): Promise<void> {
  await chatStore.openConversation(conversationId);
  scrollToBottom();
}

// ============================================================
//  主动发起会话（消息页内直接选好友开聊）
// ============================================================

function onStartChat(): void {
  newChatVisible.value = true;
}

async function onStartChatWith(friend: FriendInfo): Promise<void> {
  newChatVisible.value = false;
  try {
    await chatStore.openPrivateChat({
      userId: friend.userId,
      nickname: friend.remark || friend.nickname,
      avatar: friend.avatar,
    });
    scrollToBottom();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '发起会话失败');
  }
}

// ============================================================
//  加载更早消息（滚动到顶部触发，一次 2 天）
// ============================================================

async function onScroll(e: Event): Promise<void> {
  const el = e.target as HTMLElement;
  if (el.scrollTop > 24) return;
  await loadEarlier();
}

async function loadEarlier(): Promise<void> {
  const convId = chatStore.activeConversationId;
  if (!convId) return;
  if (chatStore.loadingMore[convId]) return;
  if (chatStore.hasMoreHistory[convId] === false) return;

  const el = messageListRef.value;
  const prevHeight = el?.scrollHeight ?? 0;
  const prevTop = el?.scrollTop ?? 0;
  const added = await chatStore.loadMore(convId);
  if (added > 0 && el) {
    await nextTick();
    // 追加内容后补偿滚动位置，避免视口跳动
    el.scrollTop = el.scrollHeight - prevHeight + prevTop;
  }
}

// ============================================================
//  本地搜索结果定位
// ============================================================

async function onSearchSelect(msg: LocalMessage): Promise<void> {
  await chatStore.openConversation(msg.conversationId);
  const found = await chatStore.locateMessage(msg.conversationId, msg.clientMsgId);
  await nextTick();
  const el = document.getElementById(`msg-${msg.clientMsgId}`);
  if (!found || !el) {
    ElMessage.warning('未能在本地记录中定位该消息');
    return;
  }
  el.scrollIntoView({ behavior: 'smooth', block: 'center' });
  highlightMsgId.value = msg.clientMsgId;
  window.setTimeout(() => {
    highlightMsgId.value = '';
  }, 2500);
}

/** 聊天记录窗口：定位到聊天位置（当前会话内） */
async function onLocateFromRecords(clientMsgId: string): Promise<void> {
  const message = chatStore.activeMessages.find((m) => m.clientMsgId === clientMsgId);
  if (!message) {
    ElMessage.warning('未能在当前会话中定位该消息');
    return;
  }
  await onSearchSelect(message);
}

// ============================================================
//  右键菜单
// ============================================================

/** 撤回时间窗：与服务端一致（2 分钟） */
const RECALL_WINDOW_MS = 2 * 60 * 1000;

/** 消息是否可撤回：本人发送且在时间窗内、尚未撤回 */
function canRecall(msg: LocalMessage): boolean {
  if (msg.senderId !== userStore.userId) return false;
  if (msg.recalled) return false;
  return Date.now() - msg.sendTime <= RECALL_WINDOW_MS;
}

/** 纯文本（用于复制 / 翻译 / 搜索） */
function plainTextOf(msg: LocalMessage): string {
  if (msg.msgType === 'FILE') return msg.mediaInfo?.fileName ?? '';
  if (msg.msgType === 'VIDEO') return `[视频] ${msg.mediaInfo?.fileName ?? ''}`;
  if (msg.msgType === 'VOICE') return `[语音 ${msg.mediaInfo?.duration ?? 0}″]`;
  if (msg.msgType === 'CALL') return '[通话]';
  if (msg.msgType === 'FORWARD') {
    const bundle = msg.extra?.forwardBundle;
    if (!bundle) return msg.content ?? '[聊天记录]';
    return `${bundle.title}\n${bundle.messages
      .map((m) => `${m.senderName}：${m.content || m.mediaInfo?.fileName || ''}`)
      .join('\n')}`;
  }
  const raw = msg.content ?? '';
  if (hasRichMarkup(raw)) {
    const div = document.createElement('div');
    div.innerHTML = sanitizeHtml(raw);
    return div.innerText;
  }
  return raw;
}

function openMessageMenu(e: MouseEvent, msg: LocalMessage): void {
  menuPos.value = { x: e.clientX, y: e.clientY };
  const items: ContextMenuItem[] = [];
  const hasText = !!plainTextOf(msg);
  items.push({ key: 'copy', label: '复制', icon: CopyDocument, disabled: !hasText });
  items.push({ key: 'zoom', label: '放大阅读', icon: ZoomIn, disabled: !hasText });
  items.push({ key: 'translate', label: '翻译', icon: Sort, disabled: !hasText });
  items.push({ key: 'search', label: '搜一搜', icon: Search, disabled: !hasText });
  items.push({ key: 'forward', label: '转发…', icon: Share });
  items.push({ key: 'favorite', label: '收藏', icon: Star });
  items.push({ key: 'multi', label: '多选', icon: CircleCheck });
  items.push({ key: 'remind', label: '提醒', icon: Timer });
  items.push({ key: 'quote', label: '引用', icon: ChatDotRound });
  if (canRecall(msg)) {
    items.push({ key: 'recall', label: '撤回该消息', divided: true });
  }
  items.push({ key: 'delete', label: '删除该消息', danger: true, divided: !canRecall(msg) });
  menuItems.value = items;
  menuMessage.value = msg;
  menuConversationId.value = '';
  menuVisible.value = true;
}

function openConversationMenu(e: MouseEvent, conversationId: string): void {
  menuPos.value = { x: e.clientX, y: e.clientY };
  const conv = chatStore.conversations.find((c) => c.conversationId === conversationId);
  menuItems.value = [
    { key: 'pin', label: conv?.pinned ? '取消置顶' : '置顶该会话', icon: Top },
    { key: 'records', label: '查看聊天记录', icon: ChatLineSquare },
    { key: 'clear', label: '清空本地记录', danger: true, divided: true },
    { key: 'deleteConv', label: '删除会话', danger: true },
  ];
  menuMessage.value = null;
  menuConversationId.value = conversationId;
  menuVisible.value = true;
}

async function onMenuSelect(key: string): Promise<void> {
  menuVisible.value = false;
  const target = menuMessage.value;
  const convId = menuConversationId.value;
  menuMessage.value = null;
  menuConversationId.value = '';
  if (target) {
    await handleMessageAction(key, target);
    return;
  }
  if (key === 'pin' && convId) {
    await onTogglePin(convId);
  } else if (key === 'records' && convId) {
    await chatStore.openConversation(convId);
    recordsVisible.value = true;
  } else if (key === 'clear' && convId) {
    await onClearConversation(convId);
  } else if (key === 'deleteConv' && convId) {
    await onDeleteConversation(convId);
  }
}

/** 单条消息的操作分发 */
async function handleMessageAction(key: string, msg: LocalMessage): Promise<void> {
  switch (key) {
    case 'copy':
      await copyText(plainTextOf(msg));
      break;
    case 'zoom':
      zoomText.value = plainTextOf(msg);
      zoomHtml.value = hasRichMarkup(msg.content ?? '') ? sanitizeHtml(msg.content ?? '') : '';
      zoomVisible.value = true;
      break;
    case 'translate':
      await openExternal(
        `https://fanyi.baidu.com/#zh/en/${encodeURIComponent(plainTextOf(msg))}`,
        '已打开翻译页面',
      );
      break;
    case 'search':
      await openExternal(
        `https://www.baidu.com/s?wd=${encodeURIComponent(plainTextOf(msg))}`,
        '已打开搜索页面',
      );
      break;
    case 'forward':
      forwardMode.value = 'each';
      selectedIds.value = [msg.clientMsgId];
      forwardVisible.value = true;
      break;
    case 'favorite':
      saveFavorite([msg]);
      break;
    case 'multi':
      enterMultiMode(msg.clientMsgId);
      break;
    case 'remind':
      remindTarget.value = msg;
      remindOption.value = '1h';
      remindVisible.value = true;
      break;
    case 'quote':
      quoteMsg.value = msg;
      composerRef.value?.focus();
      break;
    case 'recall':
      await onRecallMessage(msg);
      break;
    case 'delete':
      await onDeleteMessage(msg);
      break;
    default:
      break;
  }
}

/** 复制到剪贴板 */
async function copyText(text: string): Promise<void> {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const ta = document.createElement('textarea');
    ta.value = text;
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    document.body.removeChild(ta);
  }
  ElMessage.success('已复制');
}

/** 打开外部链接 */
async function openExternal(url: string, successMsg: string): Promise<void> {
  try {
    const opened = await window.wechat.shell.openExternal(url);
    if (opened) ElMessage.success(successMsg);
    else ElMessage.warning('链接被拦截');
  } catch {
    ElMessage.warning('无法打开外部链接');
  }
}

// ============================================================
//  收藏（本地收藏夹）
// ============================================================

/** 收藏数据结构（存 localStorage） */
interface FavoriteItem {
  id: string;
  msgType: string;
  content: string;
  senderName: string;
  conversationName: string;
  savedAt: number;
}

const FAVORITE_KEY = 'wechat_favorites';

function readFavorites(): FavoriteItem[] {
  try {
    const raw = localStorage.getItem(FAVORITE_KEY);
    return raw ? (JSON.parse(raw) as FavoriteItem[]) : [];
  } catch {
    return [];
  }
}

function saveFavorite(messages: LocalMessage[]): void {
  const list = readFavorites();
  for (const m of messages) {
    const content = plainTextOf(m);
    if (!content) continue;
    if (list.some((f) => f.id === m.clientMsgId)) continue;
    list.unshift({
      id: m.clientMsgId,
      msgType: m.msgType,
      content,
      senderName: m.senderId === userStore.userId ? '我' : senderNameOf(m),
      conversationName: activeConv.value?.targetName ?? '',
      savedAt: Date.now(),
    });
  }
  localStorage.setItem(FAVORITE_KEY, JSON.stringify(list.slice(0, 500)));
  ElMessage.success('已收藏');
}

function removeFavorite(id: string): void {
  const list = readFavorites().filter((f) => f.id !== id);
  localStorage.setItem(FAVORITE_KEY, JSON.stringify(list));
}

// ============================================================
//  提醒
// ============================================================

const REMIND_LABELS: Record<'10m' | '1h' | 'tomorrow', string> = {
  '10m': '10 分钟后',
  '1h': '1 小时后',
  tomorrow: '明天此时',
};

function confirmRemind(): void {
  const msg = remindTarget.value;
  if (!msg) return;
  const delays = { '10m': 10 * 60 * 1000, '1h': 60 * 60 * 1000, tomorrow: 24 * 60 * 60 * 1000 };
  const delay = delays[remindOption.value];
  const content = plainTextOf(msg).slice(0, 60);
  const peer = activeConv.value?.targetName ?? '聊天';
  const timer = window.setTimeout(() => {
    void window.wechat.notification.show(`提醒：${peer}`, content || '[消息]');
  }, delay);
  remindTimers.push(timer);
  remindVisible.value = false;
  ElMessage.success(`已设置${REMIND_LABELS[remindOption.value]}提醒`);
}

// ============================================================
//  多选
// ============================================================

function enterMultiMode(clientMsgId?: string): void {
  multiMode.value = true;
  if (clientMsgId && !selectedIds.value.includes(clientMsgId)) {
    selectedIds.value = [...selectedIds.value, clientMsgId];
  }
}

function exitMultiMode(): void {
  multiMode.value = false;
  selectedIds.value = [];
}

function toggleSelect(msg: LocalMessage): void {
  const idx = selectedIds.value.indexOf(msg.clientMsgId);
  if (idx >= 0) {
    selectedIds.value.splice(idx, 1);
    if (selectedIds.value.length === 0) multiMode.value = false;
  } else {
    selectedIds.value.push(msg.clientMsgId);
  }
}

/** 点击消息行：多选模式下切换选中，否则不处理 */
function onRowClick(msg: LocalMessage): void {
  if (multiMode.value) toggleSelect(msg);
}

/** 多选：复制 */
async function onMultiCopy(): Promise<void> {
  const text = selectedMessages.value.map((m) => plainTextOf(m)).filter(Boolean).join('\n');
  await copyText(text);
}

/** 多选：收藏 */
function onMultiFavorite(): void {
  saveFavorite(selectedMessages.value);
}

/** 多选：保存到云盘 */
async function onMultiSave(): Promise<void> {
  const targets = selectedMessages.value.filter(
    (m) => m.serverMsgId !== undefined && !!m.mediaInfo?.fileId,
  );
  if (targets.length === 0) {
    ElMessage.warning('所选消息里没有可保存到云盘的文件');
    return;
  }
  let okCount = 0;
  for (const m of targets) {
    try {
      await saveFromChat(m.serverMsgId as number);
      okCount += 1;
    } catch {
      // 单条失败不阻断其它
    }
  }
  ElMessage.success(`已保存 ${okCount} 个文件到云盘`);
}

/** 多选：删除 */
async function onMultiDelete(): Promise<void> {
  const count = selectedIds.value.length;
  if (count === 0) return;
  const ok = await showDangerConfirm(
    '删除消息',
    `确定删除选中的 ${count} 条本地消息吗？删除后无法恢复，且不影响对方。`,
  );
  if (!ok) return;
  await chatStore.deleteMessages([...selectedIds.value]);
  exitMultiMode();
  ElMessage.success('已删除');
}

/** 多选：逐条转发 / 合并转发（选择目标会话后执行） */
function onMultiForward(mode: 'each' | 'merge'): void {
  if (selectedIds.value.length === 0) return;
  forwardMode.value = mode;
  forwardVisible.value = true;
}

async function onForwardSelect(conv: LocalConversation): Promise<void> {
  const messages = selectedMessages.value;
  if (messages.length === 0) return;
  try {
    if (forwardMode.value === 'merge') {
      const sourceName = chatStore.activeConversation?.targetName || '聊天';
      const bundle = {
        title: `${sourceName}的聊天记录`,
        messages: messages.map((m) => ({
          senderId: m.senderId,
          senderName: m.senderId === userStore.userId
            ? (userStore.nickname || '我')
            : senderNameOf(m),
          msgType: m.msgType,
          content: m.content,
          mediaInfo: m.mediaInfo,
          sendTime: m.sendTime,
          moment: m.extra?.moment,
        })),
      };
      await chatStore.sendMessage({
        conversationId: conv.conversationId,
        conversationType: conv.conversationType,
        targetId: conv.targetId,
        msgType: 'FORWARD',
        content: `[聊天记录] ${bundle.title}`,
        // 完整聊天记录快照：接收方可点开查看每条消息（含图片/文件预览）
        extra: { forwardBundle: bundle },
      });
    } else {
      let failed = 0;
      for (const m of messages) {
        try {
          if (m.serverMsgId !== undefined) {
            // 服务端按消息 ID 复制：图片/文件的 mediaId 不依赖前端字段，避免转发失败
            await forwardMessage({
              sourceMsgId: m.serverMsgId,
              conversationType: conv.conversationType,
              targetId: conv.targetId,
            });
          } else {
            await chatStore.sendMessage({
              conversationId: conv.conversationId,
              conversationType: conv.conversationType,
              targetId: conv.targetId,
              msgType: m.msgType === 'CALL' ? 'TEXT' : m.msgType,
              content: m.msgType === 'CALL' ? '[通话]' : m.content,
              mediaInfo: m.mediaInfo,
              extra: m.extra,
            });
          }
        } catch (e: unknown) {
          failed += 1;
          console.error('转发消息失败', m.clientMsgId, e);
        }
      }
      // 服务端转发不会回推发送方 ACK，补拉一次最新窗口把新消息落到本地
      await chatStore.loadRemoteHistory(conv.conversationId, Date.now());
      if (failed > 0) {
        ElMessage.error(`${failed} 条消息转发失败，请重试`);
      }
      if (failed === messages.length) return;
    }
    ElMessage.success(`已转发到「${conv.targetName}」`);
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '转发失败');
  } finally {
    exitMultiMode();
    scrollToBottom();
  }
}

// ============================================================
//  合并转发详情
// ============================================================

/** 取消息里的聊天记录；兼容旧版「TEXT + extra.forward」摘要卡片 */
function forwardBundleOf(m: LocalMessage): ForwardBundle | null {
  if (m.msgType === 'FORWARD') {
    return m.extra?.forwardBundle ?? null;
  }
  if (m.msgType === 'TEXT' && m.extra?.forward) {
    const plain = (m.content || '')
      .replace(/<br\s*\/?>/gi, '\n')
      .replace(/<\/(p|div|li)>/gi, '\n')
      .replace(/<[^>]+>/g, '')
      .replace(/&nbsp;/gi, ' ')
      .replace(/&amp;/gi, '&');
    const lines = plain.split('\n').map((s) => s.trim()).filter(Boolean);
    const items = lines
      .filter((line) => !line.startsWith('[合并转发]'))
      .map((line) => line.replace(/^\d+\.\s*/, ''))
      .filter(Boolean)
      .map((line) => ({
        senderName: '聊天记录',
        msgType: 'TEXT' as const,
        content: line,
      }));
    if (items.length === 0) return null;
    return { title: m.extra.forward || '聊天记录', messages: items };
  }
  return null;
}

function openForwardBundle(m: LocalMessage): void {
  const bundle = forwardBundleOf(m);
  if (!bundle) return;
  activeForwardBundle.value = bundle;
  forwardBundleVisible.value = true;
}

// ============================================================
//  个人动态
// ============================================================

function openProfileCard(userId: number): void {
  profileCardUserId.value = userId;
  profileCardVisible.value = true;
}

/** 资料卡 → 独立用户动态页 */
function onCardOpenMoments(userId: number): void {
  profileCardVisible.value = false;
  router.push({ name: 'user-moments', params: { userId } });
}

/** 资料卡 → 发消息 */
async function onCardSendMessage(userId: number, card: UserCard): Promise<void> {
  profileCardVisible.value = false;
  try {
    await chatStore.openPrivateChat({
      userId,
      nickname: card.remark || card.nickname,
      avatar: card.avatar ?? undefined,
    });
    scrollToBottom();
  } catch (e: unknown) {
    ElMessage.error(e instanceof Error ? e.message : '打开会话失败');
  }
}

/** 打开聊天中分享的动态详情 */
function openMomentDetail(momentId: number): void {
  momentDetailId.value = momentId;
  momentDetailVisible.value = true;
}

function onAvatarOrNameClick(msg: LocalMessage): void {
  if (!msg.senderId || msg.senderId <= 0) return;
  openProfileCard(msg.senderId);
}

/** 从群设置里对非好友成员发起私聊 */
async function onOpenPrivateFromGroup(payload: {
  userId: number;
  name: string;
  avatar?: string;
}): Promise<void> {
  try {
    await chatStore.openPrivateChat({
      userId: payload.userId,
      nickname: payload.name,
      avatar: payload.avatar,
    });
    groupSettingsVisible.value = false;
    scrollToBottom();
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '发起会话失败');
  }
}

// ============================================================
//  破坏性操作
// ============================================================

/** 撤回消息 */
async function onRecallMessage(msg: LocalMessage): Promise<void> {
  const ok = await showDangerConfirm(
    '撤回消息',
    '确定撤回这条消息吗？撤回后双方都会看到「撤回了一条消息」。',
  );
  if (!ok) return;
  try {
    await chatStore.recallMessage(msg);
    ElMessage.success('已撤回');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '撤回失败');
  }
}

/** 置顶 / 取消置顶会话 */
async function onTogglePin(conversationId: string): Promise<void> {
  const pinned = await chatStore.togglePin(conversationId);
  ElMessage.success(pinned ? '已置顶' : '已取消置顶');
}

/** 删除单条本地消息（需二次确认） */
async function onDeleteMessage(msg: LocalMessage): Promise<void> {
  const ok = await showDangerConfirm(
    '删除消息',
    '确定删除这条本地消息吗？删除后无法恢复，且不会影响对方或其他设备上的记录。',
  );
  if (!ok) return;
  await chatStore.deleteMessage(msg.clientMsgId);
  ElMessage.success('已删除该消息');
}

/** 清空会话本地记录（需二次确认） */
async function onClearConversation(conversationId: string): Promise<void> {
  const conv = chatStore.conversations.find((c) => c.conversationId === conversationId);
  if (!conv) return;
  const ok = await showDangerConfirm(
    '清空本地记录',
    `确定清空与「${conv.targetName}」的全部本地聊天记录吗？该操作只影响本机，且不可恢复。`,
  );
  if (!ok) return;
  await chatStore.clearConversation(conversationId);
  ElMessage.success('已清空本地聊天记录');
}

/** 删除会话条目（需二次确认） */
async function onDeleteConversation(conversationId: string): Promise<void> {
  const conv = chatStore.conversations.find((c) => c.conversationId === conversationId);
  if (!conv) return;
  const ok = await showDangerConfirm(
    '删除会话',
    `确定从会话列表中删除「${conv.targetName}」吗？本地聊天记录仍会保留，对方不受影响。`,
  );
  if (!ok) return;
  await chatStore.deleteConversation(conversationId);
  ElMessage.success('已删除会话');
}

/** 网络层错误已由 http 拦截器统一提示，这里只补充业务错误提示 */
function reportError(e: unknown, fallback: string): void {
  const err = e as Error & { code?: number };
  if (err?.code !== undefined) {
    ElMessage.error(err.message || fallback);
  }
}

/** 群设置变更后刷新群成员与群列表 */
async function onGroupUpdated(): Promise<void> {
  const conv = activeConv.value;
  if (conv?.conversationType === 'GROUP') {
    try {
      currentGroupSettings.value = await groupSettings(conv.targetId);
    } catch {
      // 忽略
    }
  }
  await chatStore.loadConversations();
}
</script>

<template>
  <div class="chat-page">
    <!-- 会话列表 -->
    <aside class="conversation-list">
      <div class="list-header">
        <span>会话</span>
        <!-- 主动发起会话：不必先去「好友」页再点进来 -->
        <el-tooltip content="发起会话" placement="bottom" effect="light">
          <button
            type="button"
            class="list-add"
            aria-label="发起会话"
            @click="onStartChat"
          >
            <el-icon :size="16"><Plus /></el-icon>
          </button>
        </el-tooltip>
      </div>

      <!-- 本地记录检索 -->
      <ChatSearchPanel @select="onSearchSelect" />

      <div class="list-body">
        <div
          v-for="c in chatStore.conversations"
          :key="c.conversationId"
          class="conversation-item"
          :class="{ active: c.conversationId === chatStore.activeConversationId }"
          @click="onOpenConversation(c.conversationId)"
          @contextmenu.prevent="openConversationMenu($event, c.conversationId)"
        >
          <div class="conv-avatar">
            <UserAvatar
              :src="c.targetAvatar"
              :name="conversationBaseName(c)"
              :seed="c.targetId"
              :size="40"
            />
            <!-- 仅单聊展示对方在线状态：绿点=在线，其余状态不显示 -->
            <span v-if="isPeerOnline(c)" class="online-dot" />
          </div>
          <div class="flex-1">
            <div class="conv-name ellipsis" :title="`${conversationBaseName(c)}${conversationNickname(c) ? `（${conversationNickname(c)}）` : ''}`">
              <!-- 置顶标记 -->
              <el-icon v-if="c.pinned" class="pin-icon" :size="13"><Top /></el-icon>
              {{ conversationBaseName(c) }}<span v-if="conversationNickname(c)" class="conv-nick">（{{ conversationNickname(c) }}）</span>
            </div>
            <div class="conv-last ellipsis">{{ c.lastMsgContent || '暂无消息' }}</div>
          </div>
          <el-badge v-if="c.unreadCount > 0" :value="c.unreadCount" />
          <!-- 删除会话：悬停显现，右键菜单同样可操作 -->
          <el-tooltip content="删除会话" placement="top" effect="light">
            <button
              type="button"
              class="conv-del"
              :aria-label="`删除会话 ${conversationBaseName(c)}`"
              @click.stop="onDeleteConversation(c.conversationId)"
            >
              <el-icon :size="14"><Delete /></el-icon>
            </button>
          </el-tooltip>
        </div>
        <el-empty v-if="chatStore.conversations.length === 0" description="暂无会话" :image-size="60" />
      </div>
    </aside>

    <!-- 聊天区 -->
    <section class="chat-area">
      <template v-if="activeConv">
        <header class="chat-header">
          <span class="title" :title="`${activeDisplayName}${activeNickname ? `（${activeNickname}）` : ''}`">
            {{ activeDisplayName }}<span v-if="activeNickname" class="title-nick">（{{ activeNickname }}）</span>
          </span>
          <el-tag v-if="activeConv.status !== 'ACTIVE'" type="info" size="small">
            {{ activeConv.status === 'EXITED' ? '已退出' : '已解散' }}
          </el-tag>
          <div class="header-actions">
            <!-- 聊天记录：按类型查看历史消息 -->
            <el-tooltip content="查看聊天记录" placement="bottom" effect="light">
              <button type="button" class="header-btn" @click="recordsVisible = true">
                <el-icon :size="16"><ChatLineSquare /></el-icon>
              </button>
            </el-tooltip>
            <!-- 收藏夹 -->
            <el-tooltip content="我的收藏" placement="bottom" effect="light">
              <button type="button" class="header-btn" @click="favoritesVisible = true">
                <el-icon :size="16"><Star /></el-icon>
              </button>
            </el-tooltip>
            <!-- 群设置：截图里红框标出的位置 -->
            <el-tooltip v-if="isGroupConv" content="群聊设置" placement="bottom" effect="light">
              <button
                type="button"
                class="header-btn"
                :aria-label="`群聊设置 ${activeConv.targetName}`"
                @click="groupSettingsVisible = true"
              >
                <el-icon :size="16"><Setting /></el-icon>
              </button>
            </el-tooltip>
            <!-- 通话入口：仅单聊可用（群聊 targetId 为群 ID） -->
            <template v-if="activeConv.conversationType === 'PRIVATE'">
              <CallLauncher
                :user-id="activeConv.targetId"
                :nickname="activeDisplayName"
                :avatar="activeConv.targetAvatar"
                call-type="VOICE"
                size="small"
              />
              <CallLauncher
                :user-id="activeConv.targetId"
                :nickname="activeDisplayName"
                :avatar="activeConv.targetAvatar"
                call-type="VIDEO"
                size="small"
              />
              <!-- 与点击消息头像一致：打开对方资料卡 -->
              <el-tooltip content="查看资料" placement="bottom" effect="light">
                <button
                  type="button"
                  class="header-btn"
                  :aria-label="`查看 ${activeDisplayName} 的资料`"
                  @click="openProfileCard(activeConv.targetId)"
                >
                  <el-icon :size="16"><User /></el-icon>
                </button>
              </el-tooltip>
            </template>
          </div>
        </header>

        <div ref="messageListRef" class="message-list" @scroll="onScroll">
          <div v-if="activeMessages.length > 0" class="list-tip">
            <span v-if="chatStore.loadingMore[chatStore.activeConversationId]" class="loading-tip">
              <el-icon class="is-loading"><Loading /></el-icon>
              正在加载更早的消息…
            </span>
            <span v-else-if="chatStore.hasMoreHistory[chatStore.activeConversationId] === false">
              没有更早的消息了
            </span>
            <span v-else>向上滚动加载更早 2 天的消息</span>
          </div>

          <div
            v-for="m in activeMessages"
            :id="`msg-${m.clientMsgId}`"
            :key="m.clientMsgId"
            class="message-row"
            :class="{
              self: m.senderId === userStore.userId,
              highlight: m.clientMsgId === highlightMsgId,
              'multi-mode': multiMode,
              selected: selectedIds.includes(m.clientMsgId),
              'mentioned-me': isMentionedMe(m),
            }"
            @click="onRowClick(m)"
            @contextmenu.prevent="openMessageMenu($event, m)"
          >
            <!-- 多选勾选框 -->
            <span v-if="multiMode" class="select-box" :class="{ checked: selectedIds.includes(m.clientMsgId) }">
              <el-icon v-if="selectedIds.includes(m.clientMsgId)" :size="12"><CircleCheck /></el-icon>
            </span>

            <!-- 发送者头像：点击查看其动态 -->
            <UserAvatar
              :src="avatarOf(m)"
              :name="senderNameOf(m) || userStore.nickname"
              :seed="m.senderId"
              :size="36"
              class="msg-avatar"
              @click.stop="onAvatarOrNameClick(m)"
            />
            <div class="bubble-wrap">
              <div class="meta">
                <span
                  v-if="senderNameOf(m)"
                  class="sender clickable"
                  @click.stop="onAvatarOrNameClick(m)"
                >{{ senderNameOf(m) }}</span>
                <span class="time">{{ formatTime(m.sendTime) }}</span>
              </div>
              <div
                class="bubble"
                :class="[`status-${m.status.toLowerCase()}`, { 'is-media': isCardMsg(m) }]"
              >
                <!-- 已撤回：只展示占位文案 -->
                <div v-if="m.recalled" class="recalled-tip">
                  {{ m.senderId === userStore.userId ? '你撤回了一条消息' : '对方撤回了一条消息' }}
                </div>
                <template v-else>
                  <!-- 引用回复：气泡顶部展示被引用的内容 -->
                  <div v-if="m.extra?.quote" class="quote-block">
                    <span class="quote-sender">{{ m.extra.quote.sender }}：</span>
                    <span class="quote-text ellipsis">{{ m.extra.quote.text }}</span>
                  </div>
                  <CallMessage v-if="m.msgType === 'CALL'" :msg="m" />
                  <MomentShareCard
                    v-else-if="m.msgType === 'MOMENT'"
                    :msg="m"
                    @open="openMomentDetail"
                  />
                  <ForwardBundleCard
                    v-else-if="forwardBundleOf(m)"
                    :bundle="forwardBundleOf(m)!"
                    @open="openForwardBundle(m)"
                  />
                  <MessageMedia
                    v-else-if="isMediaMsg(m)"
                    :msg="m"
                    :align="m.senderId === userStore.userId ? 'end' : 'start'"
                  />
                  <!-- @ 提及高亮 -->
                  <div
                    v-else-if="mentionHtmlOf(m)"
                    class="rich-text"
                    v-html="mentionHtmlOf(m) ?? ''"
                  />
                  <!-- 富文本消息：内容已按白名单清洗 -->
                  <div v-else-if="richHtmlOf(m)" class="rich-text" v-html="richHtmlOf(m) ?? ''" />
                  <template v-else>{{ renderContent(m) }}</template>
                  <!-- 图文同发：媒体下方的附加说明 -->
                  <div v-if="captionOf(m)" class="media-caption">{{ captionOf(m) }}</div>
                </template>
                <el-button
                  v-if="m.status === 'FAILED'"
                  :icon="Refresh"
                  size="small"
                  text
                  type="danger"
                  @click.stop="onRetry(m)"
                >
                  重试
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <!-- 多选操作栏：替代输入区 -->
        <MessageMultiBar
          v-if="multiMode"
          :count="selectedIds.length"
          :can-save="canSaveSelected"
          @forward-each="onMultiForward('each')"
          @forward-merge="onMultiForward('merge')"
          @copy="onMultiCopy"
          @favorite="onMultiFavorite"
          @save="onMultiSave"
          @delete="onMultiDelete"
          @close="exitMultiMode"
        />

        <footer v-else class="chat-input">
          <!-- 引用预览 -->
          <div v-if="quoteMsg" class="quote-bar">
            <div class="quote-bar-main">
              <span class="quote-bar-sender">
                {{ quoteMsg.senderId === userStore.userId ? '我' : senderNameOf(quoteMsg) || '对方' }}：
              </span>
              <span class="quote-bar-text ellipsis">{{ plainTextOf(quoteMsg) }}</span>
            </div>
            <button type="button" class="quote-bar-close" @click="quoteMsg = null">
              <el-icon :size="12"><Close /></el-icon>
            </button>
          </div>
          <div v-if="uploading" class="upload-tip">
            <span class="ellipsis">正在发送 {{ uploadName }}</span>
            <el-progress :percentage="uploadProgress" :stroke-width="6" :show-text="false" />
          </div>
          <ChatComposer
            ref="composerRef"
            :mention-candidates="isGroupConv ? mentionCandidates : []"
            @send="onComposerSend"
          />
          <div class="send-bar">
            <el-button type="primary" :icon="Promotion" @click="onSend">发送</el-button>
          </div>
        </footer>
      </template>
      <el-empty v-else description="请选择一个会话开始聊天" />
    </section>

    <!-- 右键菜单 -->
    <ChatContextMenu
      :visible="menuVisible"
      :x="menuPos.x"
      :y="menuPos.y"
      :items="menuItems"
      @select="onMenuSelect"
      @close="menuVisible = false"
    />

    <!-- 发起会话 -->
    <NewChatDialog
      v-model:visible="newChatVisible"
      @select="onStartChatWith"
    />

    <!-- 群设置 -->
    <GroupSettingsDrawer
      v-model:visible="groupSettingsVisible"
      :group-id="isGroupConv ? activeConv?.targetId ?? null : null"
      @updated="onGroupUpdated"
      @open-private="onOpenPrivateFromGroup"
    />

    <!-- 聊天记录 -->
    <ChatRecordsDialog
      v-if="activeConv"
      v-model:visible="recordsVisible"
      :conversation-type="activeConv.conversationType"
      :target-id="activeConv.targetId"
      :title="activeConv.targetName"
      :members="groupMembers"
      @locate="onLocateFromRecords"
    />

    <!-- 转发 -->
    <ForwardDialog
      v-model:visible="forwardVisible"
      :conversations="chatStore.conversations"
      :title="forwardMode === 'merge' ? '合并转发到' : '逐条转发到'"
      @select="onForwardSelect"
    />

    <!-- 合并转发详情 -->
    <ForwardBundleDialog
      v-model:visible="forwardBundleVisible"
      :bundle="activeForwardBundle"
    />

    <!-- 收藏夹 -->
    <FavoritesDialog
      v-model:visible="favoritesVisible"
      @remove="removeFavorite"
    />

    <!-- 放大阅读 -->
    <el-dialog v-model="zoomVisible" title="放大阅读" width="560" append-to-body>
      <div class="zoom-content">
        <div v-if="zoomHtml" class="zoom-html" v-html="zoomHtml" />
        <div v-else class="zoom-text">{{ zoomText }}</div>
      </div>
    </el-dialog>

    <!-- 提醒 -->
    <el-dialog v-model="remindVisible" title="提醒" width="360" append-to-body>
      <div class="remind-body">
        <p class="remind-desc">选择提醒时间，到点后会通过系统通知提醒你。</p>
        <el-radio-group v-model="remindOption">
          <el-radio value="10m">10 分钟后</el-radio>
          <el-radio value="1h">1 小时后</el-radio>
          <el-radio value="tomorrow">明天此时</el-radio>
        </el-radio-group>
      </div>
      <template #footer>
        <el-button @click="remindVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmRemind">确定</el-button>
      </template>
    </el-dialog>

    <!-- 用户资料卡：先看基本资料，再进动态页 -->
    <UserProfileCardDialog
      v-model:visible="profileCardVisible"
      :user-id="profileCardUserId"
      @open-moments="onCardOpenMoments"
      @send-message="onCardSendMessage"
    />

    <!-- 聊天中分享的动态详情 -->
    <MomentDetailDialog
      v-model:visible="momentDetailVisible"
      :moment-id="momentDetailId"
      @open-user="(m) => openProfileCard(m.authorId)"
    />
  </div>
</template>

<style scoped lang="scss">
.chat-page {
  display: flex;
  width: 100%;
  height: 100%;
}
.conversation-list {
  /* 会话列表随窗口伸缩，窄屏优先把空间让给消息区 */
  width: clamp(200px, 21vw, 260px);
  flex: 0 0 auto;
  min-width: 0;
  border-right: var(--border-width) solid var(--border-color);
  background: var(--chat-list-bg);
  display: flex;
  flex-direction: column;

  .list-header {
    padding: 16px;
    font-weight: 500;
    border-bottom: var(--border-width) solid var(--border-color);
    display: flex;
    align-items: center;
    justify-content: space-between;

    /* 发起会话按钮 */
    .list-add {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 26px;
      height: 26px;
      padding: 0;
      border: none;
      border-radius: var(--radius-full);
      background: transparent;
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
  }
  .list-body {
    flex: 1;
    overflow-y: auto;
  }
  .conversation-item {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px 16px;
    cursor: pointer;
    transition: background var(--duration-fast) var(--ease-standard);

    &:hover {
      background: var(--list-item-hover-bg);
    }
    &.active {
      background: var(--list-item-active-bg);
    }

    /* 头像 + 在线绿点 */
    .conv-avatar {
      position: relative;
      flex-shrink: 0;

      .online-dot {
        position: absolute;
        top: -2px;
        right: -2px;
        width: 10px;
        height: 10px;
        border-radius: var(--radius-full);
        background: var(--success-color);
        border: 2px solid var(--chat-list-bg);
      }
    }
    .conv-name {
      font-weight: 500;
      margin-bottom: 4px;

      .conv-nick {
        font-size: 12px;
        font-weight: 400;
        color: var(--text-secondary);
      }

      /* 置顶标记 */
      .pin-icon {
        color: var(--accent-primary);
        margin-right: 2px;
        vertical-align: -1px;
      }
    }
    .conv-last {
      font-size: 12px;
      color: var(--text-secondary);
    }

    /* 删除会话按钮：默认隐藏，悬停时显现 */
    .conv-del {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 22px;
      height: 22px;
      padding: 0;
      flex-shrink: 0;
      border: none;
      border-radius: var(--radius-full);
      background: transparent;
      color: var(--text-tertiary);
      cursor: pointer;
      opacity: 0;
      transition:
        opacity var(--duration-fast) var(--ease-standard),
        background var(--duration-fast) var(--ease-standard),
        color var(--duration-fast) var(--ease-standard);

      &:hover {
        background: var(--danger-soft);
        color: var(--danger-color);
      }
    }

    &:hover .conv-del,
    .conv-del:focus-visible {
      opacity: 1;
    }
  }
}
.chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;

  .chat-header {
    padding: 12px 20px;
    background: var(--bg-surface);
    border-bottom: var(--border-width) solid var(--border-color);
    display: flex;
    align-items: center;
    gap: 8px;

    .title {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 16px;
      font-weight: 500;

      .title-nick {
        font-size: 13px;
        font-weight: 400;
        color: var(--text-secondary);
      }
    }

    /* 头部操作区靠右 */
    .header-actions {
      margin-left: auto;
      display: flex;
      align-items: center;
      gap: 4px;
    }

    .header-btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 28px;
      height: 28px;
      padding: 0;
      border: none;
      border-radius: var(--radius-full);
      background: transparent;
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
  }

  .message-list {
    flex: 1;
    overflow-y: auto;
    padding: 16px 24px;
    /* 层次由主题令牌决定：标准/玻璃下无额外分层，新拟态下为凹陷底面 */
    margin: var(--chat-stream-margin);
    border-radius: var(--chat-stream-radius);
    background: var(--chat-stream-bg);
    box-shadow: var(--chat-stream-shadow);

    .list-tip {
      margin-bottom: 12px;
      text-align: center;
      font-size: 12px;
      color: var(--text-tertiary);

      .loading-tip {
        display: inline-flex;
        align-items: center;
        gap: 6px;
      }
    }
  }
  .message-row {
    margin-bottom: 16px;
    display: flex;
    align-items: flex-start;
    gap: var(--space-2);
    justify-content: flex-start;
    border-radius: var(--radius-md);
    transition: background-color var(--duration-fast) var(--ease-standard);

    /* 多选态：整个消息行可点选 */
    &.multi-mode {
      cursor: pointer;
      padding: 4px 6px;

      &:hover {
        background: var(--bg-hover);
      }

      &.selected {
        background: var(--accent-primary-soft);
      }
    }

    /* 有人 @ 我：左侧一条强调色提示 */
    &.mentioned-me {
      box-shadow: inset 3px 0 0 var(--accent-primary);
    }

    /* 发送者头像 */
    .msg-avatar {
      flex-shrink: 0;
      background: var(--bg-disabled);
      color: var(--text-secondary);
      font-size: 13px;
      cursor: pointer;
    }

    .select-box {
      flex-shrink: 0;
      align-self: center;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 18px;
      height: 18px;
      border-radius: var(--radius-full);
      border: 1.5px solid var(--border-color);
      background: var(--bg-surface);
      color: var(--text-inverse);

      &.checked {
        border-color: var(--accent-primary);
        background: var(--accent-primary);
      }
    }

    &.self {
      /* 自己的消息靠右：头像保持在气泡右侧（不反转头像位置）
         注意：row-reverse 会把主轴起点换到右边，此时 justify-content 必须是
         flex-start（基类默认）才能靠右；写成 flex-end 反而会把整组推到左边 */
      flex-direction: row-reverse;

      .bubble-wrap {
        align-items: flex-end;
      }
      .meta {
        flex-direction: row-reverse;
      }
      .bubble:not(.is-media) {
        background: var(--chat-bubble-self-bg);
        color: var(--chat-bubble-self-text);
        box-shadow: var(--chat-bubble-self-shadow);
      }
      /* 自己发的图文消息：说明文字用气泡底色 */
      .media-caption {
        background: var(--chat-bubble-self-bg);
        color: var(--chat-bubble-self-text);
      }
      /* 自己发送的图片/文件与说明文字统一靠右 */
      .bubble.is-media {
        align-items: flex-end;
      }
    }

    &.highlight .bubble {
      box-shadow: 0 0 0 2px var(--accent-primary);
    }

    .bubble-wrap {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      max-width: min(68%, 520px);
      min-width: 0;
    }
    .meta {
      font-size: 12px;
      color: var(--text-secondary);
      margin-bottom: 4px;
      display: flex;
      gap: 8px;

      .sender.clickable {
        cursor: pointer;

        &:hover {
          color: var(--accent-primary);
        }
      }
    }
    .bubble {
      background: var(--chat-bubble-bg);
      padding: 10px 14px;
      border-radius: var(--chat-bubble-radius);
      box-shadow: var(--chat-bubble-shadow);
      word-break: break-word;
      width: fit-content;
      max-width: 100%;

      /* 引用回复 */
      .quote-block {
        margin-bottom: 6px;
        padding: 4px 8px;
        border-left: 2px solid var(--accent-primary);
        border-radius: var(--radius-sm);
        background: var(--bg-hover);
        font-size: 12px;
        color: var(--text-secondary);
        display: flex;
        gap: 2px;
        max-width: 100%;

        .quote-sender {
          flex-shrink: 0;
        }

        .quote-text {
          min-width: 0;
        }
      }

      /* 图文同发时，媒体下方的文字说明 */
      .media-caption {
        width: fit-content;
        max-width: 100%;
        margin-top: 6px;
        padding: 8px 12px;
        border-radius: var(--chat-bubble-radius);
        background: var(--chat-bubble-bg);
        color: var(--text-primary);
        font-size: 14px;
        line-height: 1.5;
        word-break: break-word;
      }

      /* 撤回后的占位提示 */
      .recalled-tip {
        font-size: 13px;
        color: var(--text-tertiary);
        font-style: italic;
      }

      /* 富文本消息 */
      .rich-text {
        word-break: break-word;

        :deep(p) {
          margin: 0 0 4px;
        }

        :deep(ul),
        :deep(ol) {
          margin: 4px 0;
          padding-left: 22px;
        }

        :deep(h1),
        :deep(h2),
        :deep(h3) {
          margin: 4px 0;
          font-size: 16px;
          font-weight: 600;
        }

        /* @ 提及高亮 */
        :deep(.at-mention) {
          color: var(--accent-primary);
          font-weight: 500;
        }
      }

      &.status-failed {
        background: var(--danger-soft);
        border: 1px solid var(--danger-color);
        color: var(--text-primary);
      }
      &.status-sending {
        opacity: 0.6;
      }
      &.is-media {
        background: transparent;
        box-shadow: none;
        padding: 0;
        /* 媒体气泡按内容收紧，避免图片与头像之间留出大片空白 */
        width: auto;
        max-width: 100%;
        display: flex;
        flex-direction: column;
        align-items: flex-start;
      }
    }
  }

  .chat-input {
    position: relative;
    background: var(--chat-input-bg);
    border-top: var(--border-width) solid var(--border-color);
    padding: 12px 24px;
    /* 层次由主题令牌决定：标准/玻璃下保持贴边通栏，新拟态下为浮起面板 */
    margin: var(--chat-input-margin);
    border-radius: var(--chat-input-radius);
    box-shadow: var(--chat-input-shadow);

    .emoji-icon {
      width: 18px;
      height: 18px;
      color: var(--text-secondary);
    }

    /* 引用预览条 */
    .quote-bar {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      margin-bottom: 6px;
      padding: 4px 8px;
      border-left: 2px solid var(--accent-primary);
      border-radius: var(--radius-sm);
      background: var(--bg-hover);
      font-size: 12px;
      color: var(--text-secondary);

      .quote-bar-main {
        flex: 1;
        min-width: 0;
        display: flex;
        gap: 2px;
      }

      .quote-bar-sender {
        flex-shrink: 0;
      }

      .quote-bar-text {
        min-width: 0;
      }

      .quote-bar-close {
        display: inline-flex;
        align-items: center;
        justify-content: center;
        width: 18px;
        height: 18px;
        padding: 0;
        border: none;
        border-radius: var(--radius-full);
        background: transparent;
        color: var(--text-tertiary);
        cursor: pointer;

        &:hover {
          background: var(--danger-soft);
          color: var(--danger-color);
        }
      }
    }

    .upload-tip {
      display: flex;
      align-items: center;
      gap: var(--space-3);
      margin-bottom: var(--space-2);
      font-size: 12px;
      color: var(--text-secondary);

      .ellipsis {
        max-width: 220px;
      }
      :deep(.el-progress) {
        flex: 1;
      }
    }
    .toolbar {
      margin-bottom: 8px;
      display: flex;
      flex-wrap: wrap;
      gap: 8px 8px;
    }
    .send-bar {
      margin-top: 8px;
      text-align: right;
    }
  }
}

/* 窄窗口：压缩会话列表与聊天区内边距，让气泡保持可读宽度 */
@media (max-width: 1120px) {
  .conversation-list {
    .list-header {
      padding: 14px 12px;
    }

    .conversation-item {
      gap: 10px;
      padding: 10px 12px;
    }

    /* 窄屏列表优先保留备注/群名，昵称放到悬停 title 中 */
    .conv-name .conv-nick {
      display: none;
    }
  }

  .chat-area {
    .chat-header {
      padding: 10px 14px;
    }

    .message-list {
      padding: 12px 14px;
    }

    .chat-input {
      padding: 10px 14px;
    }

    .message-row .bubble-wrap {
      max-width: min(74%, 520px);
    }
  }
}

.zoom-content {
  max-height: 60vh;
  overflow-y: auto;
  font-size: 16px;
  line-height: 1.8;
  color: var(--text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.remind-body {
  .remind-desc {
    margin: 0 0 12px;
    font-size: 13px;
    color: var(--text-secondary);
  }
}
</style>
