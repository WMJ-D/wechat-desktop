<script setup lang="ts">
/**
 * 分享动态到聊天：选择好友 / 群聊，发送一条 MOMENT 类型消息。
 * 对方在聊天里点击卡片即可打开动态详情（含点赞、评论）。
 */
import { computed, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { Search, Share } from '@element-plus/icons-vue';
import { useChatStore } from '@/store/chat';
import { useUserStore } from '@/store/user';
import UserAvatar from '@/components/global/UserAvatar.vue';
import type { MomentInfo } from '@/api/moment';

const props = defineProps<{
  visible: boolean;
  moment: MomentInfo | null;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'sent', conversationName: string): void;
}>();

const chatStore = useChatStore();
const userStore = useUserStore();

const keyword = ref('');
const selectedId = ref('');
const sending = ref(false);

watch(
  () => props.visible,
  (v) => {
    if (v) {
      keyword.value = '';
      selectedId.value = '';
      // 会话列表可能尚未加载（例如直接进入动态页）
      if (chatStore.conversations.length === 0) void chatStore.loadConversations();
    }
  },
);

const candidates = computed(() => {
  const kw = keyword.value.trim().toLowerCase();
  return chatStore.conversations
    .filter((c) => c.status === 'ACTIVE')
    .filter((c) => !kw || c.targetName.toLowerCase().includes(kw))
    .slice(0, 100);
});

const selectedConversation = computed(() =>
  candidates.value.find((c) => c.conversationId === selectedId.value) ?? null,
);

function authorNameOf(moment: MomentInfo): string {
  if (moment.authorId === userStore.userId) {
    return moment.authorNickname || userStore.nickname || '我';
  }
  return moment.authorNickname || `用户 #${moment.authorId}`;
}

async function onConfirm(): Promise<void> {
  const conv = selectedConversation.value;
  const moment = props.moment;
  if (!conv || !moment) {
    ElMessage.warning('请选择要分享的好友或群聊');
    return;
  }
  sending.value = true;
  try {
    const firstImage = (moment.mediaList ?? []).find((m) => m.mediaType !== 2 && m.fileUuid);
    await chatStore.sendMessage({
      conversationId: conv.conversationId,
      conversationType: conv.conversationType,
      targetId: conv.targetId,
      msgType: 'MOMENT',
      content: String(moment.id),
      extra: {
        moment: {
          momentId: moment.id,
          authorId: moment.authorId,
          authorName: authorNameOf(moment),
          text: (moment.text ?? '').slice(0, 120),
          thumbFileId: firstImage?.fileUuid,
        },
      },
    });
    ElMessage.success(`已分享到「${conv.targetName}」`);
    emit('sent', conv.targetName);
    emit('update:visible', false);
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '分享失败，请重试');
  } finally {
    sending.value = false;
  }
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="分享动态"
    width="440"
    append-to-body
    :close-on-click-modal="false"
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="share-moment-preview">
      <el-icon class="share-icon"><Share /></el-icon>
      <div class="share-text">
        <div class="share-author">{{ moment ? authorNameOf(moment) : '' }} 的动态</div>
        <div class="share-desc ellipsis">{{ moment?.text || '[图片动态]' }}</div>
      </div>
    </div>

    <el-input
      v-model="keyword"
      size="small"
      placeholder="搜索好友或群聊"
      :prefix-icon="Search"
      clearable
      class="share-search"
    />

    <div class="share-list">
      <div
        v-for="c in candidates"
        :key="c.conversationId"
        class="share-item"
        :class="{ active: selectedId === c.conversationId }"
        @click="selectedId = c.conversationId"
      >
        <UserAvatar
          :src="c.targetAvatar"
          :name="c.targetName"
          :seed="c.targetId"
          :size="34"
        />
        <div class="share-item-name">{{ c.targetName }}</div>
        <el-tag v-if="c.conversationType === 'GROUP'" size="small" type="info">群</el-tag>
      </div>
      <el-empty v-if="candidates.length === 0" description="暂无可分享的会话" :image-size="60" />
    </div>

    <template #footer>
      <el-button @click="emit('update:visible', false)">取消</el-button>
      <el-button type="primary" :loading="sending" :disabled="!selectedId" @click="onConfirm">
        分享
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="scss">
.share-moment-preview {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  padding: var(--space-3);
  border-radius: var(--radius-md);
  background: var(--bg-surface-sunken);
  margin-bottom: var(--space-3);

  .share-icon { font-size: 24px; color: var(--accent-primary); }
  .share-author { font-size: 13px; font-weight: 500; color: var(--text-primary); }
  .share-desc { font-size: 12px; color: var(--text-secondary); }
}

.share-search { margin-bottom: var(--space-2); }

.share-list {
  max-height: 320px;
  overflow-y: auto;

  .share-item {
    display: flex;
    align-items: center;
    gap: var(--space-3);
    padding: var(--space-2) var(--space-3);
    border-radius: var(--radius-sm);
    cursor: pointer;

    &:hover { background: var(--bg-hover); }
    &.active { background: var(--bg-active); }
  }

  .share-item-name { flex: 1; font-size: 13px; color: var(--text-primary); }
}
</style>
