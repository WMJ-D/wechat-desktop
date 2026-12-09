<script setup lang="ts">
/**
 * 全局弹窗顶层挂载容器
 * 业务通过 @/utils/dialog 中的函数式 API 调用，实际由 Element Plus 渲染到 body
 */
defineOptions({ name: 'GlobalDialogs' });
</script>

<template>
  <!-- 顶层挂载点：ElMessageBox / ElMessage 通过 appendTo=body 自动挂载 -->
  <div class="global-dialogs" style="display: none"></div>
</template>