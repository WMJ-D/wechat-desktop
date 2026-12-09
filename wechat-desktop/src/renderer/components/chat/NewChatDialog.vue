<script setup lang="ts">
/**
 * 发起会话弹窗：在消息页直接从好友列表中挑人开聊，
 * 不必先跳到「好友」页再点进来。
 */
import { computed, ref, watch } from 'vue';
import { Search } from '@element-plus/icons-vue';
import { useFriendStore } from '@/store/friend';
import UserAvatar from '@/components/global/UserAvatar.vue';
import type { FriendInfo } from '@shared/types';

const props = defineProps<{
  visible: boolean;
}>();

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void;
  (e: 'select', friend: FriendInfo): void;
}>();

const friendStore = useFriendStore();
const keyword = ref('');

/** 打开时刷新好友列表，保证是最新好友与最新头像 */
watch(
  () => props.visible,
  (v) => {
    if (!v) return;
    keyword.value = '';
    void friendStore.refresh().catch(() => undefined);
  },
);

const friends = computed(() => {
  const kw = keyword.value.trim().toLowerCase();
  const all = friendStore.allFriends;
  if (!kw) return all;
  return all.filter(
    (f) =>
      f.nickname.toLowerCase().includes(kw) || f.account.toLowerCase().includes(kw),
  );
});

function onSelect(friend: FriendInfo): void {
  emit('select', friend);
}

function onClose(): void {
  emit('update:visible', false);
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="发起会话"
    width="420px"
    append-to-body
    @update:model-value="onClose"
  >
    <el-input v-model="keyword" placeholder="搜索好友昵称或账号" clearable>
      <template #prefix>
        <el-icon><Search /></el-icon>
      </template>
    </el-input>

    <div class="friend-picker">
      <div
        v-for="f in friends"
        :key="f.userId"
        class="friend-option"
        @click="onSelect(f)"
      >
        <UserAvatar :src="f.avatar" :name="f.nickname" :seed="f.userId" :size="36" />
        <div class="flex-1">
          <div class="friend-name">{{ f.nickname }}</div>
          <div class="friend-account">{{ f.account }}</div>
        </div>
        <el-tag v-if="f.online" type="success" size="small">在线</el-tag>
      </div>
      <el-empty v-if="friends.length === 0" description="没有匹配的好友" :image-size="60" />
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.friend-picker {
  margin-top: var(--space-3);
  max-height: 320px;
  overflow-y: auto;
}

.friend-option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2);
  border-radius: var(--radius-md);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }
}

.friend-name {
  font-weight: 500;
}

.friend-account {
  font-size: 12px;
  color: var(--text-secondary);
}
</style>
