<script setup lang="ts">
/**
 * 富文本消息输入框
 *
 * 能力：
 * - 富文本编辑（加粗 / 斜体 / 下划线 / 删除线 / 标题 / 字号 / 颜色 / 有序无序列表 / 清除格式）
 * - 表情面板：在光标处插入
 * - 群聊 @ 提及：选择群成员后插入「@昵称 」，随消息带上 mentions 列表
 * - 粘贴文件：截图、图片、视频、任意文件都先进入「待发送」区，**不立即发送**，
 *   由 Enter 或「发送」按钮统一发出（可与文字一起发）
 * - Enter 发送、Shift+Enter 换行；中文输入法组字过程中不发送
 */
import { computed, nextTick, ref, watch } from 'vue';
import { Document, VideoPlay, Close, EditPen, List, RefreshLeft, Search, UploadFilled } from '@element-plus/icons-vue';
import EmojiPicker from './EmojiPicker.vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import { htmlToText, sanitizeHtml } from '@/utils/richText';
import { formatSize } from '@/store/cloud';
import type { MentionCandidate } from './chatComposerTypes';

const props = defineProps<{
  disabled?: boolean;
  placeholder?: string;
  /** 群聊 @ 候选人（空数组表示不展示 @ 入口） */
  mentionCandidates?: MentionCandidate[];
}>();

const emit = defineEmits<{
  (
    e: 'send',
    payload: { html: string; text: string; files: File[]; mentions: number[] },
  ): void;
}>();

const editorRef = ref<HTMLDivElement>();
const files = ref<File[]>([]);
const emojiVisible = ref(false);
const fontSize = ref('4');
const fontColor = ref('#6366f1');
/** 光标位置：切换工具栏/表情时保存，插入内容时恢复 */
let savedRange: Range | null = null;

/** @ 面板 */
const mentionVisible = ref(false);
const mentionKeyword = ref('');
/** 已插入的提及（发送时按正文是否仍包含其名字过滤） */
const pickedMentions = ref<{ userId: number; name: string }[]>([]);

const filteredCandidates = computed(() => {
  const list = props.mentionCandidates ?? [];
  const kw = mentionKeyword.value.trim();
  if (!kw) return list;
  return list.filter((m) => m.name.includes(kw));
});

const hasContent = computed(() => {
  const text = editorRef.value?.innerText?.trim() ?? '';
  return text.length > 0 || files.value.length > 0;
});

/** 记录当前选区（失焦后插入内容用） */
function saveRange(): void {
  const sel = window.getSelection();
  if (sel && sel.rangeCount > 0 && editorRef.value?.contains(sel.anchorNode ?? null)) {
    savedRange = sel.getRangeAt(0).cloneRange();
  }
}

function restoreRange(): void {
  const sel = window.getSelection();
  if (savedRange && sel) {
    sel.removeAllRanges();
    sel.addRange(savedRange);
  }
}

/** 执行富文本命令 */
function exec(command: string, value?: string): void {
  editorRef.value?.focus();
  restoreRange();
  document.execCommand(command, false, value);
  saveRange();
  syncPlaceholder();
}

const FONT_SIZES = [
  { label: '小', value: '2' },
  { label: '中', value: '4' },
  { label: '大', value: '6' },
  { label: '特大', value: '7' },
];

const FONT_COLORS = ['#6366f1', '#ef4444', '#f59e0b', '#10b981', '#0ea5e9', '#111827'];

function applyFontSize(value: string): void {
  fontSize.value = value;
  exec('fontSize', value);
}

function applyFontColor(value: string): void {
  fontColor.value = value;
  // 用 style 承载颜色，便于统一清洗
  document.execCommand('styleWithCSS', false, undefined);
  exec('foreColor', value);
}

/** 清除格式（保留文字） */
function clearFormat(): void {
  exec('removeFormat');
  exec('unlink');
}

/** 插入表情到光标处 */
function insertEmoji(emoji: string): void {
  editorRef.value?.focus();
  restoreRange();
  document.execCommand('insertText', false, emoji);
  saveRange();
  syncPlaceholder();
}

/** 同步占位提示（contenteditable 无 placeholder 属性） */
function syncPlaceholder(): void {
  const el = editorRef.value;
  if (!el) return;
  const empty = (el.innerText ?? '').trim().length === 0;
  el.classList.toggle('is-empty', empty);
  el.setAttribute('data-placeholder', empty ? (props.placeholder ?? '') : '');
}

/** 粘贴：文件进入待发送区，文字走默认粘贴 */
function onPaste(e: ClipboardEvent): void {
  const list = Array.from(e.clipboardData?.files ?? []);
  if (list.length === 0) return;
  e.preventDefault();
  addFiles(list);
}

/** 拖拽入框：只接管文件，普通文字拖动仍交给 contenteditable 默认处理 */
const dragOver = ref(false);

function hasFileDrag(e: DragEvent): boolean {
  return Array.from(e.dataTransfer?.types ?? []).includes('Files');
}

function onDragEnter(e: DragEvent): void {
  if (props.disabled || !hasFileDrag(e)) return;
  e.preventDefault();
  dragOver.value = true;
}

function onDragOver(e: DragEvent): void {
  if (props.disabled || !hasFileDrag(e)) return;
  // 阻止 Electron 默认打开拖入的文件，同时允许 drop 事件
  e.preventDefault();
  if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy';
}

function onDragLeave(e: DragEvent): void {
  const host = e.currentTarget as HTMLElement | null;
  if (host && e.relatedTarget instanceof Node && host.contains(e.relatedTarget)) {
    // 仍然在输入框内部移动，保持高亮
    return;
  }
  resetDrag();
}

function resetDrag(): void {
  dragOver.value = false;
}

function onDrop(e: DragEvent): void {
  if (props.disabled || !hasFileDrag(e)) return;
  e.preventDefault();
  const list = Array.from(e.dataTransfer?.files ?? []);
  resetDrag();
  if (list.length === 0) return;
  addFiles(list);
  editorRef.value?.focus();
}

/** 待发送附件去重（同名同大小视为同一个） */
function addFiles(list: File[]): void {
  for (const file of list) {
    const dup = files.value.some((f) => f.name === file.name && f.size === file.size);
    if (!dup) files.value.push(file);
  }
}

function removeFile(index: number): void {
  files.value.splice(index, 1);
}

/** 通过文件选择器挑选附件（不立即发送） */
async function pickFiles(kind: 'FILE' | 'VIDEO'): Promise<void> {
  const filters =
    kind === 'VIDEO'
      ? [{ name: '视频文件', extensions: ['mp4', 'mov', 'avi', 'mkv', 'webm', 'm4v'] }]
      : undefined;
  const paths = await window.wechat.file.select({ multi: true, filters });
  if (!paths || paths.length === 0) return;
  for (const path of paths) {
    const fileName = path.split(/[\\/]/).pop() || 'file';
    let stat: { size: number; isFile: boolean; mtime: number };
    try {
      stat = await window.wechat.file.stat(path);
    } catch {
      continue;
    }
    if (!stat.isFile || stat.size === 0) continue;
    const base64 = await window.wechat.file.readAsBase64(path);
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
    const file = new File([bytes], fileName);
    addFiles([file]);
  }
}

/** 取编辑器内的 HTML（已清洗） */
function currentHtml(): string {
  return sanitizeHtml(editorRef.value?.innerHTML ?? '');
}

// ============================================================
//  群聊 @ 提及
// ============================================================

function toggleMentionPanel(): void {
  mentionVisible.value = !mentionVisible.value;
  if (mentionVisible.value) {
    mentionKeyword.value = '';
    saveRange();
  }
}

/** 选择成员：在光标处插入「@昵称 」并登记到 mentions */
function onPickMention(candidate: MentionCandidate): void {
  const token = `@${candidate.name} `;
  editorRef.value?.focus();
  restoreRange();
  document.execCommand('insertText', false, token);
  saveRange();
  syncPlaceholder();
  if (!pickedMentions.value.some((m) => m.userId === candidate.userId)) {
    pickedMentions.value.push({ userId: candidate.userId, name: candidate.name });
  }
  mentionVisible.value = false;
  mentionKeyword.value = '';
}

/** 发送时只保留正文中仍然存在的提及 */
function resolveMentions(plainText: string): number[] {
  if (!plainText) return [];
  return pickedMentions.value
    .filter((m) => plainText.includes(`@${m.name}`))
    .map((m) => m.userId);
}

/** 发送：文字（富文本）+ 待发送附件 */
function send(): void {
  if (props.disabled) return;
  const html = currentHtml();
  const text = htmlToText(html);
  const pending = [...files.value];
  if (!text && pending.length === 0) return;
  emit('send', { html, text, files: pending, mentions: resolveMentions(text) });
  clear();
}

/** 清空编辑器与待发送附件 */
function clear(): void {
  if (editorRef.value) editorRef.value.innerHTML = '';
  files.value = [];
  pickedMentions.value = [];
  mentionVisible.value = false;
  syncPlaceholder();
}

/** 聚焦编辑器 */
function focus(): void {
  editorRef.value?.focus();
}

function onKeydown(e: KeyboardEvent): void {
  if (e.key !== 'Enter' || e.shiftKey) return;
  // 中文输入法组字过程中不能发送
  if (e.isComposing || (e as KeyboardEvent & { keyCode?: number }).keyCode === 229) return;
  e.preventDefault();
  send();
}

watch(
  () => props.disabled,
  (v) => {
    if (editorRef.value) editorRef.value.contentEditable = v ? 'false' : 'true';
  },
);

defineExpose({ send, clear, focus });
</script>

<template>
  <div
    class="composer"
    :class="{ 'drag-over': dragOver }"
    @dragenter="onDragEnter"
    @dragover="onDragOver"
    @dragleave="onDragLeave"
    @drop="onDrop"
    @dragend="resetDrag"
  >
    <!-- 拖拽文件提示 -->
    <div v-if="dragOver" class="drop-overlay">
      <el-icon :size="26"><UploadFilled /></el-icon>
      <span>松开鼠标，添加到待发送</span>
    </div>

    <!-- 待发送附件 -->
    <div v-if="files.length" class="pending-files">
      <div v-for="(f, i) in files" :key="`${f.name}_${f.size}`" class="pending-file">
        <el-icon class="pending-icon"><Document /></el-icon>
        <span class="pending-name ellipsis" :title="f.name">{{ f.name }}</span>
        <span class="pending-size">{{ formatSize(f.size) }}</span>
        <button type="button" class="pending-remove" @click="removeFile(i)">
          <el-icon :size="12"><Close /></el-icon>
        </button>
      </div>
    </div>

    <!-- 编辑区 -->
    <div
      ref="editorRef"
      class="editor"
      contenteditable="true"
      spellcheck="false"
      data-placeholder="输入消息，Enter 发送 / Shift+Enter 换行；可粘贴或拖入截图、文件"
      @keydown="onKeydown"
      @paste="onPaste"
      @input="syncPlaceholder"
      @keyup="saveRange"
      @mouseup="saveRange"
      @blur="saveRange"
    ></div>

    <!-- 工具栏 -->
    <div class="composer-toolbar">
      <el-tooltip content="表情" placement="top" effect="light">
        <button type="button" class="tool-btn" @click="emojiVisible = !emojiVisible">
          <span class="tool-emoji">😊</span>
        </button>
      </el-tooltip>

      <!-- 群聊才展示 @ 入口 -->
      <el-tooltip
        v-if="(mentionCandidates?.length ?? 0) > 0"
        content="提醒谁看（@群成员）"
        placement="top"
        effect="light"
      >
        <button
          type="button"
          class="tool-btn tool-at"
          :class="{ active: mentionVisible }"
          @click="toggleMentionPanel"
        >
          @
        </button>
      </el-tooltip>

      <el-tooltip content="加粗" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('bold')">
          <span class="tool-bold">B</span>
        </button>
      </el-tooltip>
      <el-tooltip content="斜体" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('italic')">
          <span class="tool-italic">I</span>
        </button>
      </el-tooltip>
      <el-tooltip content="下划线" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('underline')">
          <span class="tool-underline">U</span>
        </button>
      </el-tooltip>
      <el-tooltip content="删除线" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('strikeThrough')">
          <span class="tool-strike">S</span>
        </button>
      </el-tooltip>

      <el-dropdown trigger="click" @command="applyFontSize">
        <button type="button" class="tool-btn tool-text">字号</button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item v-for="s in FONT_SIZES" :key="s.value" :command="s.value">
              {{ s.label }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-dropdown trigger="click" @command="applyFontColor">
        <button type="button" class="tool-btn tool-color">
          <span class="color-dot" :style="{ background: fontColor }" />
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item v-for="c in FONT_COLORS" :key="c" :command="c">
              <span class="color-dot" :style="{ background: c }" />
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-tooltip content="标题" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('formatBlock', 'H3')">
          <el-icon :size="15"><EditPen /></el-icon>
        </button>
      </el-tooltip>
      <el-tooltip content="无序列表" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="exec('insertUnorderedList')">
          <el-icon :size="15"><List /></el-icon>
        </button>
      </el-tooltip>
      <el-tooltip content="清除格式" placement="top" effect="light">
        <button type="button" class="tool-btn" @mousedown.prevent @click="clearFormat">
          <el-icon :size="15"><RefreshLeft /></el-icon>
        </button>
      </el-tooltip>

      <span class="toolbar-spacer" />

      <el-tooltip content="发送文件" placement="top" effect="light">
        <button type="button" class="tool-btn" @click="pickFiles('FILE')">
          <el-icon :size="16"><Document /></el-icon>
        </button>
      </el-tooltip>
      <el-tooltip content="发送视频" placement="top" effect="light">
        <button type="button" class="tool-btn" @click="pickFiles('VIDEO')">
          <el-icon :size="16"><VideoPlay /></el-icon>
        </button>
      </el-tooltip>
    </div>

    <!-- @ 成员选择面板 -->
    <div v-if="mentionVisible" class="mention-panel" @mousedown.prevent>
      <div class="mention-search">
        <el-input
          v-model="mentionKeyword"
          size="small"
          placeholder="搜索群成员"
          :prefix-icon="Search"
          clearable
        />
      </div>
      <div class="mention-list">
        <button
          v-for="c in filteredCandidates"
          :key="c.userId"
          type="button"
          class="mention-item"
          @click="onPickMention(c)"
        >
          <UserAvatar :src="c.avatar" :name="c.name" :seed="c.userId" :size="26" />
          <span class="mention-name ellipsis">{{ c.name }}</span>
        </button>
        <div v-if="filteredCandidates.length === 0" class="mention-empty">没有匹配的成员</div>
      </div>
      <div class="mention-hint">选择后会在输入框插入「@昵称」，并提醒对方</div>
    </div>

    <!-- 表情面板 -->
    <EmojiPicker :visible="emojiVisible" @select="insertEmoji" @close="emojiVisible = false" />
  </div>
</template>

<style scoped lang="scss">
.composer {
  position: relative;
}

.drop-overlay {
  position: absolute;
  inset: 0;
  z-index: 20;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border: 1px dashed var(--accent-primary);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--bg-surface) 82%, transparent);
  color: var(--accent-primary);
  font-size: 13px;
  pointer-events: none;
  backdrop-filter: blur(1px);
}

.editor {
  min-height: 74px;
  max-height: 220px;
  overflow-y: auto;
  padding: 8px 10px;
  border-radius: var(--radius-md);
  background: var(--chat-editor-bg);
  box-shadow: var(--chat-editor-shadow);
  color: var(--text-primary);
  font-size: 14px;
  line-height: 1.6;
  outline: none;
  word-break: break-word;
  transition: box-shadow var(--duration-fast) var(--ease-standard);

  .composer.drag-over & {
    box-shadow: 0 0 0 2px var(--accent-primary), var(--chat-editor-shadow);
  }

  &.is-empty::before {
    content: attr(data-placeholder);
    color: var(--text-placeholder);
    pointer-events: none;
  }

  :deep(p) {
    margin: 0 0 4px;
  }

  :deep(ul),
  :deep(ol) {
    margin: 4px 0;
    padding-left: 22px;
  }
}

.composer-toolbar {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-top: 6px;

  .toolbar-spacer {
    flex: 1;
  }
}

.tool-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 28px;
  height: 28px;
  padding: 0 6px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
    color: var(--text-primary);
  }

  &.active {
    background: var(--accent-primary-soft);
    color: var(--accent-primary);
  }
}

.tool-at {
  font-size: 15px;
  font-weight: 600;
}

.tool-emoji {
  font-size: 17px;
  line-height: 1;
}

.tool-bold {
  font-weight: 700;
}

.tool-italic {
  font-style: italic;
  font-family: Georgia, serif;
}

.tool-underline {
  text-decoration: underline;
}

.tool-strike {
  text-decoration: line-through;
}

.tool-text {
  font-size: 12px;
}

.color-dot {
  display: inline-block;
  width: 14px;
  height: 14px;
  border-radius: var(--radius-full);
  border: 1px solid var(--border-color-light);
}

.pending-files {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-bottom: 6px;
}

.pending-file {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 240px;
  padding: 4px 8px;
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color-light);
  font-size: 12px;
  color: var(--text-secondary);

  .pending-icon {
    flex-shrink: 0;
    color: var(--accent-primary);
  }

  .pending-name {
    max-width: 120px;
  }

  .pending-size {
    color: var(--text-tertiary);
  }

  .pending-remove {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 16px;
    height: 16px;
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

/* @ 成员面板：浮在输入框上方 */
.mention-panel {
  position: absolute;
  left: 0;
  bottom: calc(100% + 8px);
  z-index: 40;
  width: 260px;
  max-height: 320px;
  display: flex;
  flex-direction: column;
  padding: var(--space-2);
  background: var(--bg-surface-raised);
  border: var(--border-width) solid var(--border-color-light);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);

  .mention-search {
    margin-bottom: var(--space-2);
  }

  .mention-list {
    flex: 1;
    overflow-y: auto;
    max-height: 220px;
  }

  .mention-item {
    display: flex;
    align-items: center;
    gap: var(--space-2);
    width: 100%;
    padding: 6px 8px;
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--text-primary);
    font-size: 13px;
    cursor: pointer;
    text-align: left;

    &:hover {
      background: var(--bg-hover);
    }

    .mention-name {
      flex: 1;
    }
  }

  .mention-empty {
    padding: var(--space-3);
    text-align: center;
    font-size: 12px;
    color: var(--text-tertiary);
  }

  .mention-hint {
    margin-top: var(--space-2);
    padding-top: var(--space-2);
    border-top: var(--border-width) solid var(--border-color-light);
    font-size: 11px;
    color: var(--text-tertiary);
  }
}
</style>
