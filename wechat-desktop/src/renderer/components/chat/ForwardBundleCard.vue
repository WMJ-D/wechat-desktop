<script setup lang="ts">
/**
 * 合并转发卡片：展示标题 + 前几条摘要，点击打开完整聊天记录。
 */
import { computed } from 'vue';
import { ChatLineSquare } from '@element-plus/icons-vue';
import type { ForwardBundle, ForwardedMessageSnapshot } from '@shared/types';
import { stripHtml } from '@shared/richText';

const props = defineProps<{
  bundle: ForwardBundle;
}>();

const emit = defineEmits<{
  (e: 'open'): void;
}>();

const preview = computed(() => props.bundle.messages.slice(0, 3));

function lineOf(m: ForwardedMessageSnapshot): string {
  const mime = (m.mediaInfo?.mimeType ?? '').toLowerCase();
  const name = m.mediaInfo?.fileName || m.content || '文件';
  if (m.msgType === 'FILE') return mime.startsWith('image/') ? '[图片]' : `[文件] ${name}`;
  if (m.msgType === 'VIDEO') return `[视频] ${name}`;
  if (m.msgType === 'VOICE') return '[语音]';
  if (m.msgType === 'EMOJI') return m.content || '[表情]';
  if (m.msgType === 'MOMENT') return '[动态]';
  if (m.msgType === 'FORWARD') return '[聊天记录]';
  if (m.msgType === 'CALL') return '[通话]';
  return stripHtml(m.content || '').replace(/\s+/g, ' ').slice(0, 30);
}
</script>

<template>
  <button type="button" class="forward-card" @click.stop="emit('open')">
    <div class="forward-head">
      <el-icon><ChatLineSquare /></el-icon>
      <span class="forward-title">{{ bundle.title }}</span>
    </div>
    <div class="forward-lines">
      <div v-for="(m, i) in preview" :key="i" class="forward-line">
        <span class="forward-sender">{{ m.senderName }}：</span>
        <span class="forward-text">{{ lineOf(m) }}</span>
      </div>
    </div>
    <div class="forward-foot">
      <span>共 {{ bundle.messages.length }} 条消息</span>
      <span class="forward-more">点击查看 ›</span>
    </div>
  </button>
</template>

<style scoped lang="scss">
.forward-card {
  display: block;
  width: 260px;
  max-width: 100%;
  padding: 10px 12px;
  border: none;
  border-radius: 10px;
  text-align: left;
  cursor: pointer;
  color: var(--text-primary);
  background: var(--bg-card, var(--bg-page));
  box-shadow: var(--shadow-raised-sm, 0 1px 2px rgba(0, 0, 0, 0.06));

  &:hover { filter: brightness(0.985); }
}

.forward-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
}

.forward-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.forward-lines {
  margin-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.forward-line {
  display: flex;
  gap: 2px;
  font-size: 12px;
  line-height: 1.4;
  color: var(--text-secondary);
}

.forward-sender { flex-shrink: 0; color: var(--text-tertiary, var(--text-secondary)); }

.forward-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.forward-foot {
  display: flex;
  justify-content: space-between;
  margin-top: 8px;
  padding-top: 6px;
  border-top: 1px dashed var(--border-color-light, rgba(0, 0, 0, 0.08));
  font-size: 11px;
  color: var(--text-tertiary, var(--text-secondary));
}

.forward-more { color: var(--accent-primary, #6b7cff); }
</style>
