<script setup lang="ts">
/**
 * 通用右键菜单：消息操作、会话操作共用。
 * 支持图标、分隔线、禁用态与危险项（删除 / 撤回等红色文案）。
 */
import { computed, onBeforeUnmount, onMounted } from 'vue';
import type { ContextMenuItem } from './contextMenuTypes';

const props = defineProps<{
  visible: boolean;
  x: number;
  y: number;
  items: ContextMenuItem[];
}>();

const emit = defineEmits<{
  (e: 'select', key: string): void;
  (e: 'close'): void;
}>();

const MENU_WIDTH = 176;

/** 贴边时向内偏移，避免菜单超出视口；高度按项数估算 */
const style = computed(() => {
  const estimated = props.items.reduce((sum, i) => sum + (i.divided ? 41 : 34), 16);
  return {
    left: `${Math.max(4, Math.min(props.x, window.innerWidth - MENU_WIDTH - 8))}px`,
    top: `${Math.max(4, Math.min(props.y, window.innerHeight - estimated - 8))}px`,
  };
});

function onItemClick(item: ContextMenuItem): void {
  if (item.disabled) return;
  emit('select', item.key);
}

function onDocClick(): void {
  if (props.visible) emit('close');
}

function onDocContextMenu(e: MouseEvent): void {
  if (!props.visible) return;
  const target = e.target as HTMLElement | null;
  // 菜单内部右键不关闭；其它位置右键视为重新定位，由调用方处理
  if (target?.closest?.('.ctx-menu')) return;
  emit('close');
}

function onKeydown(e: KeyboardEvent): void {
  if (e.key === 'Escape' && props.visible) emit('close');
}

onMounted(() => {
  // click 用冒泡阶段：菜单容器已阻止冒泡，点击菜单项不会被误判为外部点击
  document.addEventListener('click', onDocClick);
  // contextmenu 用捕获阶段：先于触发菜单的元素处理，避免刚打开就被关闭
  document.addEventListener('contextmenu', onDocContextMenu, true);
  document.addEventListener('keydown', onKeydown);
});

onBeforeUnmount(() => {
  document.removeEventListener('click', onDocClick);
  document.removeEventListener('contextmenu', onDocContextMenu, true);
  document.removeEventListener('keydown', onKeydown);
});
</script>

<template>
  <teleport to="body">
    <div v-if="visible" class="ctx-menu" :style="style" @click.stop @contextmenu.prevent>
      <template v-for="item in items" :key="item.key">
        <div v-if="item.divided" class="ctx-divider" />
        <button
          type="button"
          class="ctx-item"
          :class="{ danger: item.danger, disabled: item.disabled }"
          :disabled="item.disabled"
          @click="onItemClick(item)"
        >
          <el-icon v-if="item.icon" class="ctx-icon" :size="15">
            <component :is="item.icon" />
          </el-icon>
          <span class="ctx-label">{{ item.label }}</span>
        </button>
      </template>
    </div>
  </teleport>
</template>

<style scoped lang="scss">
.ctx-menu {
  position: fixed;
  z-index: 3000;
  min-width: 160px;
  padding: var(--space-1);
  background: var(--bg-surface-raised);
  border: var(--border-width) solid var(--border-color-light);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-md);

  .ctx-divider {
    height: 1px;
    margin: 4px 6px;
    background: var(--border-color-light);
  }

  .ctx-item {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    padding: var(--space-2) var(--space-3);
    border: none;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--text-primary);
    font-size: 13px;
    text-align: left;
    cursor: pointer;
    transition: background var(--duration-fast) var(--ease-standard);

    .ctx-icon {
      color: var(--text-secondary);
      flex-shrink: 0;
    }

    &:hover:not(.disabled) {
      background: var(--bg-hover);

      .ctx-icon {
        color: var(--accent-primary);
      }
    }

    &.danger {
      color: var(--danger-color);

      .ctx-icon {
        color: var(--danger-color);
      }

      &:hover:not(.disabled) {
        background: var(--danger-soft);
      }
    }

    &.disabled {
      color: var(--text-placeholder);
      cursor: not-allowed;

      .ctx-icon {
        color: var(--text-placeholder);
      }
    }
  }
}
</style>
