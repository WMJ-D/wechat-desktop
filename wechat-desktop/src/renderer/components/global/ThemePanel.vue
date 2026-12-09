<script setup lang="ts">
/**
 * 主题设置面板
 * 三种视觉风格：标准风格 / 液态玻璃 / 新拟态
 */
import { computed } from 'vue';
import { Check } from '@element-plus/icons-vue';
import { useSettingsStore } from '@/store/settings';
import { THEMES, type ThemeId } from '@/utils/theme';

const settingsStore = useSettingsStore();

const emit = defineEmits<{ (e: 'close'): void }>();

const currentTheme = computed(() => settingsStore.theme);

function select(theme: ThemeId): void {
  settingsStore.setTheme(theme);
}
</script>

<template>
  <div class="theme-panel">
    <div class="panel-header">
      <span class="panel-title">外观主题</span>
      <span class="panel-subtitle">选择应用的视觉风格，设置立即生效并自动保存</span>
    </div>

    <div class="theme-list">
      <button
        v-for="t in THEMES"
        :key="t.id"
        type="button"
        class="theme-card"
        :class="{ active: currentTheme === t.id }"
        @click="select(t.id)"
      >
        <!-- 缩略预览：用真实令牌渲染，直观反映该主题的观感 -->
        <div class="preview" :style="{ background: t.preview.bg }">
          <div class="preview-sidebar" :style="{ background: t.preview.shadow }"></div>
          <div class="preview-body">
            <div
              class="preview-surface"
              :style="{ background: t.preview.surface, boxShadow: `0 2px 8px ${t.preview.shadow}` }"
            ></div>
            <div
              class="preview-line"
              :style="{ background: t.preview.accent, width: '45%' }"
            ></div>
            <div class="preview-line faint" :style="{ background: t.preview.shadow, width: '65%' }"></div>
          </div>
        </div>

        <div class="theme-info">
          <div class="theme-name">
            {{ t.name }}
            <el-icon v-if="currentTheme === t.id" class="check"><Check /></el-icon>
          </div>
          <div class="theme-desc">{{ t.description }}</div>
        </div>
      </button>
    </div>
  </div>
</template>

<style scoped lang="scss">
.theme-panel {
  padding: 4px;
}
.panel-header {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 16px;
}
.panel-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}
.panel-subtitle {
  font-size: 12px;
  color: var(--text-secondary);
}
.theme-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.theme-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 10px;
  border-radius: var(--radius-lg);
  border: var(--border-width) solid var(--border-color-light);
  background: var(--bg-surface);
  cursor: pointer;
  text-align: left;
  transition:
    border-color var(--duration-fast) var(--ease-standard),
    background var(--duration-fast) var(--ease-standard),
    box-shadow var(--duration-fast) var(--ease-standard);

  &:hover {
    background: var(--bg-hover);
  }

  &.active {
    border-color: var(--accent-primary);
    background: var(--accent-primary-soft);
  }
}
.preview {
  display: flex;
  width: 92px;
  height: 58px;
  flex-shrink: 0;
  border-radius: var(--radius-md);
  overflow: hidden;
  box-shadow: var(--shadow-xs);
}
.preview-sidebar {
  width: 18px;
  opacity: 0.85;
}
.preview-body {
  flex: 1;
  padding: 7px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.preview-surface {
  height: 18px;
  border-radius: 4px;
}
.preview-line {
  height: 4px;
  border-radius: 2px;
  opacity: 0.85;
}
.preview-line.faint {
  opacity: 0.5;
}
.theme-info {
  flex: 1;
  min-width: 0;
}
.theme-name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);

  .check {
    color: var(--accent-primary);
    font-size: 16px;
  }
}
.theme-desc {
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.5;
}
</style>
