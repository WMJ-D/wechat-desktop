<script setup lang="ts">
/**
 * 聊天中的动态分享卡片：展示作者 / 摘要 / 首图，点击打开动态详情。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { Picture } from '@element-plus/icons-vue';
import { downloadMedia } from '@/api/media';
import type { LocalMessage } from '@shared/types';

const props = defineProps<{ msg: LocalMessage }>();

const emit = defineEmits<{
  (e: 'open', momentId: number): void;
}>();

const thumbUrl = ref('');
const thumbFailed = ref(false);

const snapshot = computed(() => props.msg.extra?.moment);
const momentId = computed(() => {
  if (snapshot.value?.momentId) return snapshot.value.momentId;
  const n = Number(props.msg.content);
  return Number.isFinite(n) ? n : null;
});

async function loadThumb(fileId?: string): Promise<void> {
  if (!fileId) return;
  thumbFailed.value = false;
  try {
    const blob = await downloadMedia(fileId);
    if (thumbUrl.value) URL.revokeObjectURL(thumbUrl.value);
    thumbUrl.value = URL.createObjectURL(blob);
  } catch {
    thumbFailed.value = true;
  }
}

watch(() => snapshot.value?.thumbFileId, (id) => { void loadThumb(id); }, { immediate: true });

onBeforeUnmount(() => {
  if (thumbUrl.value) URL.revokeObjectURL(thumbUrl.value);
});

function onOpen(): void {
  if (momentId.value) emit('open', momentId.value);
}
</script>

<template>
  <div class="moment-share-card" @click="onOpen">
    <div class="ms-head">
      <span class="ms-author">{{ snapshot?.authorName || '好友' }} 的动态</span>
    </div>
    <div class="ms-main">
      <div class="ms-text">{{ snapshot?.text || '[图片动态]' }}</div>
      <div class="ms-thumb">
        <img v-if="thumbUrl" :src="thumbUrl" alt="" />
        <div v-else-if="!thumbFailed" class="ms-thumb-placeholder">
          <el-icon><Picture /></el-icon>
        </div>
      </div>
    </div>
    <div class="ms-foot">点击查看详情</div>
  </div>
</template>

<style scoped lang="scss">
.moment-share-card {
  width: 260px;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color-light);
  cursor: pointer;
  transition: box-shadow 0.15s ease;

  &:hover { box-shadow: var(--shadow-sm); }

  .ms-head {
    font-size: 12px;
    color: var(--text-secondary);
    margin-bottom: var(--space-2);
  }

  .ms-main {
    display: flex;
    gap: var(--space-2);
    align-items: flex-start;
  }

  .ms-text {
    flex: 1;
    font-size: 13px;
    color: var(--text-primary);
    line-height: 1.5;
    max-height: 60px;
    overflow: hidden;
    word-break: break-word;
  }

  .ms-thumb {
    width: 56px;
    height: 56px;
    flex-shrink: 0;
    border-radius: var(--radius-sm);
    overflow: hidden;
    background: var(--bg-surface-sunken);
    display: flex;
    align-items: center;
    justify-content: center;

    img { width: 100%; height: 100%; object-fit: cover; }
    .ms-thumb-placeholder { color: var(--text-tertiary); font-size: 20px; }
  }

  .ms-foot {
    margin-top: var(--space-2);
    padding-top: var(--space-2);
    border-top: var(--border-width) solid var(--border-color-light);
    font-size: 11px;
    color: var(--accent-primary);
  }
}
</style>
