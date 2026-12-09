<script setup lang="ts">
/**
 * 我的收藏（本地收藏夹）
 * 数据存放在渲染进程 localStorage 的 wechat_favorites 键，与具体账号无关。
 */
import { ref, watch } from 'vue';
import { Delete } from '@element-plus/icons-vue';

const props = defineProps<{ visible: boolean }>();

const emit = defineEmits<{
  (e: 'update:visible', v: boolean): void;
  (e: 'remove', id: string): void;
}>();

interface FavoriteItem {
  id: string;
  msgType: string;
  content: string;
  senderName: string;
  conversationName: string;
  savedAt: number;
}

const KEY = 'wechat_favorites';
const list = ref<FavoriteItem[]>([]);

watch(
  () => props.visible,
  (v) => {
    if (v) reload();
  },
);

function reload(): void {
  try {
    const raw = localStorage.getItem(KEY);
    list.value = raw ? (JSON.parse(raw) as FavoriteItem[]) : [];
  } catch {
    list.value = [];
  }
}

function onRemove(item: FavoriteItem): void {
  emit('remove', item.id);
  reload();
}

function formatTime(ts: number): string {
  return new Date(ts).toLocaleString('zh-CN');
}
</script>

<template>
  <el-dialog
    :model-value="visible"
    title="我的收藏"
    width="520"
    append-to-body
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="favorites">
      <div v-for="f in list" :key="f.id" class="fav-item">
        <div class="fav-main">
          <div class="fav-meta">
            <span>{{ f.senderName }}</span>
            <span class="dot">·</span>
            <span>{{ f.conversationName }}</span>
            <span class="dot">·</span>
            <span>{{ formatTime(f.savedAt) }}</span>
          </div>
          <div class="fav-content">{{ f.content }}</div>
        </div>
        <el-button
          :icon="Delete"
          size="small"
          text
          type="danger"
          @click="onRemove(f)"
        />
      </div>
      <el-empty v-if="list.length === 0" description="还没有收藏内容" :image-size="60" />
    </div>
  </el-dialog>
</template>

<style scoped lang="scss">
.favorites {
  max-height: 55vh;
  overflow-y: auto;
}

.fav-item {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: 8px 4px;
  border-bottom: var(--border-width) solid var(--border-color-light);

  .fav-main {
    flex: 1;
    min-width: 0;
  }

  .fav-meta {
    font-size: 11px;
    color: var(--text-tertiary);
    margin-bottom: 2px;

    .dot {
      margin: 0 3px;
    }
  }

  .fav-content {
    font-size: 13px;
    color: var(--text-primary);
    line-height: 1.5;
    word-break: break-word;
  }
}
</style>
