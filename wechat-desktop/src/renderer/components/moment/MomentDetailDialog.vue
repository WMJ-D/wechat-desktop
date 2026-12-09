<script setup lang="ts">
/**
 * 动态详情弹窗：聊天中点击动态分享卡片打开。
 * 展示正文、媒体、点赞、评论与分享，复用 MomentItem。
 */
import { ref, watch } from 'vue';
import { getMoment, type MomentInfo } from '@/api/moment';
import MomentItem from '@/components/moment/MomentItem.vue';
import MomentShareDialog from '@/components/moment/MomentShareDialog.vue';

const props = defineProps<{
  visible: boolean;
  momentId: number | null;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'open-user', moment: MomentInfo): void;
}>();

const loading = ref(false);
const moment = ref<MomentInfo | null>(null);
const error = ref('');
const shareVisible = ref(false);

async function load(id: number): Promise<void> {
  loading.value = true;
  error.value = '';
  moment.value = null;
  try {
    moment.value = await getMoment(id);
  } catch (e: unknown) {
    error.value = (e as Error).message || '动态不存在或无权查看';
  } finally {
    loading.value = false;
  }
}

watch(
  () => [props.visible, props.momentId] as const,
  ([visible, id]) => {
    if (visible && id) void load(id);
  },
  { immediate: true },
);

function onUpdated(next: MomentInfo): void {
  moment.value = next;
}

function onDeleted(): void {
  emit('update:visible', false);
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="动态详情"
    width="560"
    append-to-body
    class="moment-detail-dialog"
    @update:model-value="emit('update:visible', $event)"
  >
    <div v-loading="loading" class="detail-body">
      <el-empty v-if="error" :description="error" :image-size="80" />
      <MomentItem
        v-else-if="moment"
        :moment="moment"
        default-comments-open
        @updated="onUpdated"
        @deleted="onDeleted"
        @share="shareVisible = true"
        @open-user="emit('open-user', $event)"
      />
    </div>
  </el-dialog>

  <MomentShareDialog v-model:visible="shareVisible" :moment="moment" />
</template>

<style scoped lang="scss">
.detail-body {
  min-height: 120px;
  max-height: 68vh;
  overflow-y: auto;
}
</style>
