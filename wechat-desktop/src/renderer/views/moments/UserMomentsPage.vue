<script setup lang="ts">
/**
 * 独立用户动态页：从资料卡「动态」进入。
 * 数据严格按目标用户 + 当前登录用户的可见范围查询。
 */
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { ArrowLeft } from '@element-plus/icons-vue';
import { useMomentStore } from '@/store/moment';
import { getUserCard, type UserCard } from '@/api/user';
import MomentItem from '@/components/moment/MomentItem.vue';
import MomentShareDialog from '@/components/moment/MomentShareDialog.vue';
import MomentDetailDialog from '@/components/moment/MomentDetailDialog.vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import type { MomentInfo } from '@/api/moment';

const route = useRoute();
const router = useRouter();
const momentStore = useMomentStore();

const card = ref<UserCard | null>(null);
const loadingCard = ref(false);
const shareVisible = ref(false);
const shareMoment = ref<MomentInfo | null>(null);
const detailVisible = ref(false);
const detailMomentId = ref<number | null>(null);

const userId = computed(() => Number(route.params.userId));
const displayName = computed(() => card.value?.remark || card.value?.nickname || '用户动态');
const moments = computed(() => momentStore.userList);

async function load(): Promise<void> {
  if (!Number.isFinite(userId.value) || userId.value <= 0) return;
  loadingCard.value = true;
  try {
    const [c] = await Promise.all([
      getUserCard(userId.value),
      momentStore.openUserMoments(userId.value),
    ]);
    card.value = c;
  } finally {
    loadingCard.value = false;
  }
}

onMounted(load);
watch(userId, load);

function goBack(): void {
  if (window.history.length > 1) router.back();
  else router.push({ name: 'moments' });
}

function onOpenUser(moment: MomentInfo): void {
  if (moment.authorId !== userId.value) {
    router.push({ name: 'user-moments', params: { userId: moment.authorId } });
  }
}

function onShare(moment: MomentInfo): void {
  shareMoment.value = moment;
  shareVisible.value = true;
}

function onOpenDetail(moment: MomentInfo): void {
  detailMomentId.value = moment.id;
  detailVisible.value = true;
}

function onUpdated(moment: MomentInfo): void {
  const idx = momentStore.userList.findIndex((m) => m.id === moment.id);
  if (idx >= 0) momentStore.userList[idx] = moment;
}

function onDeleted(id: number): void {
  momentStore.userList = momentStore.userList.filter((m) => m.id !== id);
}
</script>

<template>
  <div class="user-moments-page">
    <header class="page-head">
      <el-button text :icon="ArrowLeft" @click="goBack">返回</el-button>
      <UserAvatar
        :src="card?.avatar ?? undefined"
        :name="displayName"
        :seed="userId"
        :size="38"
      />
      <div class="head-main">
        <div class="head-name">{{ displayName }}</div>
        <div class="head-sub">
          微信号：{{ card?.account || '—' }}
          <span v-if="card?.self" class="tag">我</span>
          <span v-else-if="card?.friend" class="tag">好友</span>
        </div>
      </div>
      <div class="head-count">{{ moments.length }} 条动态</div>
    </header>

    <main v-loading="loadingCard || momentStore.userLoading" class="page-body">
      <el-empty
        v-if="!moments.length && !momentStore.userLoading"
        description="暂无对你可见的动态"
      />
      <MomentItem
        v-for="m in moments"
        :key="m.id"
        :moment="m"
        clickable-detail
        @updated="onUpdated"
        @deleted="onDeleted"
        @share="onShare"
        @open-user="onOpenUser"
        @open-detail="onOpenDetail"
      />
      <div v-if="moments.length" class="load-more">
        <el-button
          v-if="momentStore.userHasMore"
          :loading="momentStore.userLoading"
          @click="momentStore.loadMoreUserMoments()"
        >
          加载更多
        </el-button>
        <span v-else class="no-more">没有更多了</span>
      </div>
    </main>

    <MomentShareDialog v-model:visible="shareVisible" :moment="shareMoment" />
    <MomentDetailDialog
      v-model:visible="detailVisible"
      :moment-id="detailMomentId"
      @open-user="(m) => router.push({ name: 'user-moments', params: { userId: m.authorId } })"
    />
  </div>
</template>

<style scoped lang="scss">
.user-moments-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--bg-page);
}

.page-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 18px 24px;
  background: var(--bg-card, var(--bg-page));
  border-bottom: 1px solid var(--border-subtle, rgba(0, 0, 0, 0.06));
}

.head-main { flex: 1; min-width: 0; }
.head-name { font-size: 17px; font-weight: 600; color: var(--text-primary); }
.head-sub { margin-top: 3px; font-size: 12px; color: var(--text-secondary); }

.tag {
  margin-left: 8px;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  color: var(--color-primary, #6b7cff);
  background: color-mix(in srgb, var(--color-primary, #6b7cff) 12%, transparent);
}

.head-count { font-size: 12px; color: var(--text-secondary); }

.page-body {
  flex: 1;
  overflow-y: auto;
  padding: 18px 24px 32px;
  max-width: 760px;
  width: 100%;
  margin: 0 auto;
  box-sizing: border-box;
}

.load-more { display: flex; justify-content: center; padding: 14px 0; }
.no-more { font-size: 12px; color: var(--text-secondary); }
</style>
