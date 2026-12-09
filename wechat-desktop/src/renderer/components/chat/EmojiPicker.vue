<script setup lang="ts">
/**
 * 表情选择面板：网格展示内置表情，支持关键字检索与分类切换。
 * 面板本体由父组件定位（position: absolute），此处只负责内容与交互。
 */
import { computed, ref, watch } from 'vue';
import { Search } from '@element-plus/icons-vue';
import {
  EMOJI_CATEGORIES,
  loadRecentEmoji,
  saveRecentEmoji,
  searchEmoji,
  type EmojiEntry,
} from '@/utils/emoji';

const props = defineProps<{
  visible: boolean;
}>();

const emit = defineEmits<{
  (e: 'select', emoji: string): void;
  (e: 'close'): void;
}>();

const keyword = ref('');
const activeKey = ref(EMOJI_CATEGORIES[0].key);
const recent = ref<string[]>(loadRecentEmoji());

// 打开时重置检索状态，避免上次搜索残留
watch(
  () => props.visible,
  (v) => {
    if (v) {
      keyword.value = '';
      recent.value = loadRecentEmoji();
    }
  },
);

/** 检索结果非空时展示检索面板，否则展示分类面板 */
const searchResults = computed<EmojiEntry[]>(() => searchEmoji(keyword.value));

const activeCategory = computed(
  () => EMOJI_CATEGORIES.find((c) => c.key === activeKey.value) ?? EMOJI_CATEGORIES[0],
);

function onPick(emoji: string): void {
  recent.value = saveRecentEmoji(emoji);
  emit('select', emoji);
}
</script>

<template>
  <div v-if="visible" class="emoji-picker">
    <!-- 检索 -->
    <div class="picker-search">
      <el-input v-model="keyword" size="small" placeholder="搜索表情" clearable>
        <template #prefix>
          <el-icon><Search /></el-icon>
        </template>
      </el-input>
    </div>

    <!-- 检索结果 -->
    <div v-if="keyword.trim()" class="picker-body">
      <div v-if="searchResults.length === 0" class="picker-empty">没有匹配的表情</div>
      <div class="emoji-grid">
        <button
          v-for="item in searchResults"
          :key="item.char"
          type="button"
          class="emoji-cell"
          :title="item.kw"
          @click="onPick(item.char)"
        >
          {{ item.char }}
        </button>
      </div>
    </div>

    <!-- 分类面板 -->
    <template v-else>
      <div class="picker-body">
        <!-- 最近使用 -->
        <div v-if="recent.length" class="picker-section">
          <div class="section-title">最近使用</div>
          <div class="emoji-grid">
            <button
              v-for="char in recent"
              :key="`recent_${char}`"
              type="button"
              class="emoji-cell"
              @click="onPick(char)"
            >
              {{ char }}
            </button>
          </div>
        </div>

        <!-- 当前分类 -->
        <div class="picker-section">
          <div class="section-title">{{ activeCategory.label }}</div>
          <div class="emoji-grid">
            <button
              v-for="item in activeCategory.items"
              :key="item.char"
              type="button"
              class="emoji-cell"
              :title="item.kw"
              @click="onPick(item.char)"
            >
              {{ item.char }}
            </button>
          </div>
        </div>
      </div>

      <!-- 分类标签栏 -->
      <div class="picker-tabs">
        <button
          v-for="c in EMOJI_CATEGORIES"
          :key="c.key"
          type="button"
          class="tab-cell"
          :class="{ active: c.key === activeKey }"
          :title="c.label"
          @click="activeKey = c.key"
        >
          {{ c.icon }}
        </button>
      </div>
    </template>
  </div>
</template>

<style scoped lang="scss">
.emoji-picker {
  position: absolute;
  bottom: 100%;
  left: 0;
  margin-bottom: 8px;
  width: 360px;
  max-width: 100%;
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-lg);
  z-index: 20;
  overflow: hidden;
}

.picker-search {
  padding: var(--space-2);
  border-bottom: var(--border-width) solid var(--border-color-light);
}

.picker-body {
  max-height: 260px;
  overflow-y: auto;
  padding: var(--space-2);
}

.picker-section {
  margin-bottom: var(--space-3);

  &:last-child {
    margin-bottom: 0;
  }
}

.section-title {
  font-size: 12px;
  color: var(--text-tertiary);
  margin-bottom: var(--space-2);
}

.emoji-grid {
  display: grid;
  grid-template-columns: repeat(10, 1fr);
  gap: 2px;
}

.emoji-cell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  font-size: 20px;
  line-height: 1;
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }
}

.picker-empty {
  padding: var(--space-4);
  text-align: center;
  font-size: 12px;
  color: var(--text-tertiary);
}

.picker-tabs {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  padding: var(--space-2);
  border-top: var(--border-width) solid var(--border-color-light);
  background: var(--bg-surface-sunken);
}

.tab-cell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }

  &.active {
    background: var(--accent-primary-soft);
  }
}
</style>
