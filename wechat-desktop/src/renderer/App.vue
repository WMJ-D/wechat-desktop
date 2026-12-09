<script setup lang="ts">
import { onMounted } from 'vue';
import { ChatDotRound } from '@element-plus/icons-vue';
import { useUserStore } from '@/store/user';
import GlobalDialogs from '@/components/global/GlobalDialogs.vue';
import GlobalTransferCenter from '@/components/global/GlobalTransferCenter.vue';
import GlobalCallContainer from '@/components/global/GlobalCallContainer.vue';

const userStore = useUserStore();

/**
 * 是否显示自绘标题条。
 * 仅 Windows 隐藏了系统标题栏（见 main/index.ts 的 titleBarStyle），
 * 其余平台仍使用系统标题栏，不需要这一条。
 */
const showTitleBar = navigator.userAgent.includes('Windows');

onMounted(() => {
  // 应用启动时尝试恢复登录态
  void userStore.tryRestoreSession();
});
</script>

<template>
  <div id="wechat-root">
    <!-- 自绘标题条：整条可拖拽移动窗口，右侧由系统绘制控制按钮 -->
    <div v-if="showTitleBar" class="app-titlebar">
      <el-icon class="app-titlebar-icon" :size="15"><ChatDotRound /></el-icon>
      <span class="app-titlebar-title">WeChat IM</span>
    </div>

    <div class="app-body">
      <router-view />

      <!-- 全局挂载：确认弹窗、消息提示、传输任务中心 -->
      <GlobalDialogs />
      <GlobalTransferCenter />

      <!-- 全局通话容器：呼出/来电/通话中 -->
      <GlobalCallContainer />
    </div>
  </div>
</template>

<style lang="scss">
html,
body,
#app,
#wechat-root {
  height: 100%;
  margin: 0;
  padding: 0;
  overflow: hidden;
}

#wechat-root {
  display: flex;
  flex-direction: column;
}

.app-titlebar {
  flex: none;
  height: var(--titlebar-height);
  padding: 0 12px;
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--titlebar-bg);
  color: var(--titlebar-symbol);
  font-size: 12px;
  user-select: none;
  /* 整条作为窗口拖拽区；双击最大化、右键系统菜单等原生行为保持不变 */
  -webkit-app-region: drag;

  .app-titlebar-icon {
    color: var(--accent-primary);
  }

  .app-titlebar-title {
    letter-spacing: 0.2px;
  }
}

.app-body {
  flex: 1;
  min-height: 0;
  position: relative;
  overflow: hidden;
}
</style>