<script setup lang="ts">
/**
 * 统一头像：有真实头像就显示图片，没有就显示生成式图标（identicon）。
 * 图案由 seed（用户ID/群ID）决定，稳定不变。
 */
import { computed } from 'vue';
import { buildIdenticon } from '@/utils/avatar';
import { resolveAssetUrl } from '@/utils/apiUrl';

const props = withDefaults(
  defineProps<{
    /** 真实头像地址 */
    src?: string;
    /** 名称（无 seed 时参与散列） */
    name?: string;
    /** 稳定标识：用户ID / 群ID，决定生成图案 */
    seed?: string | number;
    size?: number;
    shape?: 'circle' | 'square';
  }>(),
  { size: 40, shape: 'circle' },
);

/** 真实头像地址（服务端可能写死 localhost，统一按后端基址改写） */
const imageUrl = computed(() => resolveAssetUrl(props.src));

const hasImage = computed(() => !!imageUrl.value);

const icon = computed(() =>
  buildIdenticon(props.seed ?? props.name ?? '?'),
);
</script>

<template>
  <el-avatar v-if="hasImage" :size="size" :shape="shape" :src="imageUrl" />
  <span
    v-else
    class="identicon"
    :class="shape"
    :style="{ width: `${size}px`, height: `${size}px` }"
  >
    <svg
      :width="size"
      :height="size"
      viewBox="0 0 5 5"
      shape-rendering="crispEdges"
      aria-hidden="true"
    >
      <rect width="5" height="5" :fill="icon.bg" />
      <rect
        v-for="(cell, idx) in icon.cells"
        :key="idx"
        :x="cell.x"
        :y="cell.y"
        width="1"
        height="1"
        :fill="icon.fg"
      />
    </svg>
  </span>
</template>

<style scoped lang="scss">
.identicon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  flex-shrink: 0;
  background: var(--bg-disabled);

  &.circle {
    border-radius: var(--radius-full);
  }

  &.square {
    border-radius: var(--radius-md);
  }

  svg {
    display: block;
  }
}
</style>
