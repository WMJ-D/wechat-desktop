<script setup lang="ts">
/**
 * 某个用户的动态抽屉（点击头像 / 昵称打开）
 *
 * 数据来源：GET /moments/user/{userId}
 * 服务端已按动态的可见范围过滤；互动能力复用 MomentItem。
 */
import { computed, ref, watch } from 'vue';
import { useMomentStore } from '@/store/moment';
import { useUserStore } from '@/store/user';
import MomentItem from '@/components/moment/MomentItem.vue';
import MomentShareDialog from '@/components/moment/MomentShareDialog.vue';
import type { MomentInfo } from '@/api/moment';

const props = defineProps<{
  visible: boolean;
  userId: number | null;
  userName?: string;
  userAvatar?: string;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
}>();

const momentStore = useMomentStore();
const userStore = useUserStore();

const isSelf = computed(() => props.userId === userStore.userId);
const displayName = computed(() => {
  if (isSelf.value) return userStore.nickname || '我';
  return props.userName || `用户 #${props.userId ?? ''}`;
});

const shareVisible = ref(false);
const shareMoment = ref<MomentInfo | null>(null);

watch(
  () => [props.visible, props.userId] as const,
  async ([visible, userId]) => {
    if (!visible || !userId) return;
    await momentStore.openUserMoments(userId);
  },
  { immediate: true },
);

async function onDeleted(id: number): Promise<void> {
  await momentStore.remove(id);
}

function onUpdated(next: MomentInfo): void {
  const index = momentStore.userList.findIndex((m) => m.id === next.id);
  if (index >= 0) momentStore.userList.splice(index, 1, next);
}

function onShare(moment: MomentInfo): void {
  shareMoment.value = moment;
  shareVisible.value = true;
}
</script>

<template>
  <el-drawer
    :model-value="visible"
    :title="`${displayName}的动态`"
    size="440px"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <div v-loading="momentStore.userLoading" class="user-moments">
      <el-empty
        v-if="momentStore.userList.length === 0 && !momentStore.userLoading"
        description="暂无可见的动态"
        :image-size="70"
      />

      <MomentItem
        v-for="m in momentStore.userList"
        :key="m.id"
        :moment="m"
        compact
        @deleted="onDeleted"
        @updated="onUpdated"
        @share="onShare"
        @open-user="() => {}"
      />

      <div v-if="momentStore.userHasMore" class="load-more">
        <el-button size="small" :loading="momentStore.userLoading" @click="momentStore.loadMoreUserMoments">
          加载更多
        </el-button>
      </div>
    </div>

    <MomentShareDialog v-model:visible="shareVisible" :moment="shareMoment" />
  </el-drawer>
</template>

<style scoped lang="scss">
.user-moments {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}
.load-more {
  text-align: center;
  padding: var(--space-3);
}
</style>
