<script setup lang="ts">
/**
 * 合并转发详情：逐条展示聊天记录。
 * 图片/视频/语音真实预览，普通文件保留下载按钮，不再只显示文件名。
 */
import { computed } from 'vue';
import MessageMedia from '@/components/chat/MessageMedia.vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import type { ForwardBundle, ForwardedMessageSnapshot, LocalMessage } from '@shared/types';
import { stripHtml } from '@shared/richText';

const props = defineProps<{
  visible: boolean;
  bundle: ForwardBundle | null;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
}>();

const messages = computed(() => props.bundle?.messages ?? []);

function textOf(m: ForwardedMessageSnapshot): string {
  return stripHtml(m.content ?? '').replace(/\r\n/g, '\n');
}

function needsMedia(m: ForwardedMessageSnapshot): boolean {
  return ['FILE', 'VIDEO', 'VOICE', 'EMOJI'].includes(m.msgType) && !!m.mediaInfo?.fileId;
}

function asLocalMessage(m: ForwardedMessageSnapshot, index: number): LocalMessage {
  return {
    clientMsgId: `forward-${index}`,
    conversationId: 'forward-preview',
    conversationType: 'PRIVATE',
    senderId: m.senderId ?? 0,
    senderNickname: m.senderName,
    msgType: m.msgType,
    content: m.content,
    mediaInfo: m.mediaInfo,
    mediaRemoteId: m.mediaInfo?.fileId,
    status: 'SENT',
    sendTime: m.sendTime ?? Date.now(),
    createTime: m.sendTime ?? Date.now(),
  };
}

function formatTime(ts?: number): string {
  if (!ts) return '';
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    width="560px"
    append-to-body
    align-center
    class="forward-bundle-dialog"
    @update:model-value="emit('update:visible', $event)"
  >
    <template #header>
      <div class="fb-header">
        <div class="fb-title">{{ bundle?.title || '聊天记录' }}</div>
        <div class="fb-sub">共 {{ messages.length }} 条消息</div>
      </div>
    </template>

    <div class="fb-body">
      <div v-for="(m, i) in messages" :key="i" class="fb-item">
        <UserAvatar :name="m.senderName" :seed="m.senderId ?? i" :size="30" class="fb-avatar" />
        <div class="fb-main">
          <div class="fb-meta">
            <span class="fb-name">{{ m.senderName }}</span>
            <span v-if="m.sendTime" class="fb-time">{{ formatTime(m.sendTime) }}</span>
          </div>

          <div v-if="needsMedia(m)" class="fb-media">
            <MessageMedia :msg="asLocalMessage(m, i)" />
          </div>
          <div v-else-if="m.msgType === 'MOMENT'" class="fb-text fb-moment">
            [动态] {{ m.moment?.text || '' }}
          </div>
          <div v-else-if="m.msgType === 'FORWARD'" class="fb-text">[聊天记录]</div>
          <div v-else-if="m.msgType === 'CALL'" class="fb-text">[通话]</div>
          <div v-else class="fb-text">{{ textOf(m) }}</div>
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.fb-header { padding-right: 24px; }
.fb-title { font-size: 16px; font-weight: 600; color: var(--text-primary); }
.fb-sub { margin-top: 3px; font-size: 12px; color: var(--text-secondary); }

.fb-body {
  max-height: 60vh;
  overflow-y: auto;
  padding: 4px 2px 8px;
}

.fb-item {
  display: flex;
  gap: 10px;
  padding: 12px 4px;
  border-bottom: 1px solid var(--border-color-light, rgba(0, 0, 0, 0.06));

  &:last-child { border-bottom: none; }
}

.fb-avatar { flex-shrink: 0; margin-top: 2px; }
.fb-main { flex: 1; min-width: 0; }

.fb-meta { display: flex; align-items: center; gap: 8px; }
.fb-name { font-size: 13px; font-weight: 500; color: var(--text-primary); }
.fb-time { font-size: 11px; color: var(--text-tertiary, var(--text-secondary)); }

.fb-text {
  margin-top: 5px;
  font-size: 13px;
  line-height: 1.65;
  color: var(--text-primary);
  white-space: pre-wrap;
  word-break: break-word;
}

.fb-moment { color: var(--text-secondary); }

.fb-media {
  margin-top: 6px;
  max-width: 320px;
}
</style>
