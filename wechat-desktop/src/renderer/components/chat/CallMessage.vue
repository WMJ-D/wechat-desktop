<script setup lang="ts">
/**
 * 通话记录消息：独立于普通文字气泡展示，
 * 内容为「呼叫方向 · 呼叫类型 · 通话结果」（已接通时带时长）。
 *
 * 方向由消息发送方（主叫）推导：发送方是当前登录用户为「呼出」，否则为「呼入」
 * （spec 5.8.7 / 6.8.3）。文案与会话列表摘要共用 utils/callMessage，保证口径一致。
 */
import { computed } from 'vue';
import { Phone, VideoCamera } from '@element-plus/icons-vue';
import { useUserStore } from '@/store/user';
import { formatCallText, parseCallContent } from '@/utils/callMessage';
import type { LocalMessage } from '@shared/types';

const props = defineProps<{
  msg: LocalMessage;
}>();

const userStore = useUserStore();

/** 当前用户是发送方（主叫）即为呼出 */
const outgoing = computed(() => props.msg.senderId === userStore.userId);

/** 视频通话用摄像机图标，语音通话用电话图标 */
const isVideo = computed(() => (parseCallContent(props.msg.content)?.typeText ?? '').includes('视频'));

const text = computed(() => formatCallText(props.msg.content, outgoing.value));
</script>

<template>
  <div class="call-record">
    <el-icon class="call-icon" :size="15">
      <VideoCamera v-if="isVideo" />
      <Phone v-else />
    </el-icon>
    <span class="call-text">{{ text }}</span>
  </div>
</template>

<style scoped lang="scss">
.call-record {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px 12px;
  border-radius: var(--radius-md);
  border: var(--border-width) solid var(--border-color-light);
  background: var(--bg-surface);
  box-shadow: var(--shadow-xs);
  font-size: 13px;
  color: var(--text-secondary);
  max-width: 100%;

  .call-icon {
    color: var(--accent-primary);
    flex-shrink: 0;
  }

  .call-text {
    word-break: break-word;
  }
}
</style>
