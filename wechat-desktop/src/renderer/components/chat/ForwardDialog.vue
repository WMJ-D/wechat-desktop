<script setup lang="ts">
/**
 * 转发目标选择：从现有会话里挑一个，把消息转发过去。
 */
import { computed, ref, watch } from 'vue';
import { Search } from '@element-plus/icons-vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import type { LocalConversation } from '@shared/types';

const props = defineProps<{
  visible: boolean;
  conversations: LocalConversation[];
  title?: string;
}>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'select', conv: LocalConversation): void;
}>();

const keyword = ref('');

watch(
  () => props.visible,
  (v) => {
    if (v) keyword.value = '';
  },
);

const filtered = computed(() => {
  const kw = keyword.value.trim();
  if (!kw) return props.conversations;
  return props.conversations.filter((c) => c.targetName.includes(kw));
});

function onPick(conv: LocalConversation): void {
  emit('select', conv);
  emit('update:visible', false);
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    :title="title || '转发到'"
    width="380"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <el-input
      v-model="keyword"
      placeholder="搜索会话"
      :prefix-icon="Search"
      clearable
      class="forward-search"
    />
    <div class="forward-list">
      <button
        v-for="c in filtered"
        :key="c.conversationId"
        type="button"
        class="forward-item"
        @click="onPick(c)"
      >
        <UserAvatar
          :src="c.targetAvatar"
          :name="c.targetName"
          :seed="c.targetId"
          :size="34"
        />
        <div class="item-main">
          <div class="item-name ellipsis">{{ c.targetName }}</div>
          <div class="item-type">
            {{ c.conversationType === 'GROUP' ? '群聊' : '单聊' }}
          </div>
        </div>
      </button>
      <el-empty v-if="filtered.length === 0" description="没有可选的会话" :image-size="50" />
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.forward-search {
  margin-bottom: var(--space-2);
}

.forward-list {
  max-height: 320px;
  overflow-y: auto;
}

.forward-item {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: 100%;
  padding: 8px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  text-align: left;
  cursor: pointer;

  &:hover {
    background: var(--bg-hover);
  }

  .item-main {
    flex: 1;
    min-width: 0;
  }

  .item-name {
    font-size: 13px;
    color: var(--text-primary);
  }

  .item-type {
    font-size: 11px;
    color: var(--text-tertiary);
  }
}
</style>
