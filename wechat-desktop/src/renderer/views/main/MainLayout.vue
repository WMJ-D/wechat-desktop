<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import {
  ChatDotRound, User, UserFilled, Camera, FolderOpened, SwitchButton, Brush, Setting, Download,
  MagicStick,
} from '@element-plus/icons-vue';
import { useUserStore } from '@/store/user';
import { useSettingsStore } from '@/store/settings';
import { useChatStore } from '@/store/chat';
import { useFriendStore } from '@/store/friend';
import { useUpdateStore } from '@/store/update';
import { useAiStore } from '@/store/ai';
import { wsClient } from '@/services/websocket/WSClient';
import { logoutApi } from '@/api/auth';
import { showDangerConfirm } from '@/utils/dialog';
import ThemePanel from '@/components/global/ThemePanel.vue';
import UserAvatar from '@/components/global/UserAvatar.vue';
import AiAssistantPanel from '@/components/ai/AiAssistantPanel.vue';

const route = useRoute();
const router = useRouter();
const userStore = useUserStore();
const settingsStore = useSettingsStore();
const chatStore = useChatStore();
const friendStore = useFriendStore();
const updateStore = useUpdateStore();
const aiStore = useAiStore();
const themeDialogVisible = ref(false);

const menus = [
  { name: 'Chat', label: '消息', icon: ChatDotRound },
  { name: 'Friends', label: '好友', icon: User },
  { name: 'Groups', label: '群聊', icon: UserFilled },
  { name: 'Moments', label: '动态', icon: Camera },
  { name: 'Cloud', label: '云盘', icon: FolderOpened },
];

const activeMenu = computed(() =>
  route.name === 'user-moments' ? 'Moments' : (route.name as string),
);

function navigate(name: string) {
  void router.push({ name });
}

/** 头像下拉菜单命令 */
function onUserCommand(cmd: string): void {
  if (cmd === 'logout') {
    void onLogout();
  } else if (cmd === 'theme') {
    themeDialogVisible.value = true;
  } else if (cmd === 'profile') {
    void router.push({ name: 'Profile' });
  }
}

async function onLogout() {
  const ok = await showDangerConfirm(
    '退出登录',
    '确定退出当前账号吗？退出后需要重新登录，本地消息记录将保留。',
  );
  if (!ok) return;
  try {
    await logoutApi();
  } catch {
    // 即使后端退出失败，也继续本地清理
  }
  wsClient.disconnect();
  userStore.clearSession();
  try {
    await window.wechat.db.close();
  } catch {
    // 忽略
  }
  void router.replace({ name: 'Login' });
}

onMounted(() => {
  if (userStore.token && userStore.wsUrl) {
    wsClient.connect(userStore.wsUrl, userStore.token);
    // 加载本地会话，未读角标依赖此数据
    void (async () => {
      await chatStore.loadHiddenConversations();
      await chatStore.loadConversations();
    })();
    // 拉取最新本人资料（头像/昵称可能已变更）
    void userStore.refreshProfile();
    // 在线状态轮询：服务端不推送上下线，靠定时刷新好友列表获取
    friendStore.startPresencePolling();
  }
  // 版本更新探针
  void updateStore.init();
});

onUnmounted(() => {
  friendStore.stopPresencePolling();
  wsClient.disconnect();
});

/** 点击「有新版本」：直接下载安装包 */
async function onDownloadUpdate(): Promise<void> {
  await updateStore.download();
}
</script>

<template>
  <div class="main-layout">
    <aside class="sidebar">
      <!-- 头像下拉菜单（含退出登录） -->
      <el-dropdown trigger="click" placement="right-start" @command="onUserCommand">
        <div class="user-info clickable">
          <UserAvatar
            :src="userStore.user?.avatar"
            :name="userStore.nickname"
            :seed="userStore.userId"
            :size="40"
          />
          <div class="nickname ellipsis">{{ userStore.nickname }}</div>
        </div>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item disabled>
              <div class="account-info">
                <div class="account-nickname">{{ userStore.nickname }}</div>
                <div class="account-id">{{ userStore.user?.account }}</div>
              </div>
            </el-dropdown-item>
            <el-dropdown-item divided command="profile">
              <el-icon><Setting /></el-icon> 个人资料
            </el-dropdown-item>
            <el-dropdown-item divided command="theme">
              <el-icon><Brush /></el-icon> 外观主题
            </el-dropdown-item>
            <el-dropdown-item divided command="logout">
              <el-icon><SwitchButton /></el-icon> 退出登录
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <nav class="menu">
        <div
          v-for="m in menus"
          :key="m.name"
          class="menu-item"
          :class="{ active: activeMenu === m.name }"
          @click="navigate(m.name)"
        >
          <span class="menu-icon">
            <el-icon :size="22"><component :is="m.icon" /></el-icon>
            <!-- 未读数角标：0 时不显示 -->
            <el-badge
              v-if="m.name === 'Chat' && chatStore.totalUnread > 0"
              :value="chatStore.totalUnread"
              :max="99"
              class="menu-badge"
            />
          </span>
          <span>{{ m.label }}</span>
        </div>
      </nav>

      <div class="bottom">
        <!-- AI 助手：右侧可折叠面板，展开后可边聊边观察页面变化 -->
        <el-tooltip content="AI 助手" placement="right" effect="light">
          <button
            type="button"
            class="sidebar-action"
            :class="{ 'is-active': aiStore.open }"
            aria-label="AI 助手"
            @click="aiStore.togglePanel()"
          >
            <el-icon :size="18"><MagicStick /></el-icon>
          </button>
        </el-tooltip>
        <!-- 版本更新提示：有新版本时出现，点击下载安装包 -->
        <el-tooltip
          v-if="updateStore.hasUpdate"
          :content="`发现新版本 ${updateStore.latest?.version}，点击下载`"
          placement="right"
          effect="light"
        >
          <button type="button" class="sidebar-action is-update" @click="onDownloadUpdate">
            <el-icon :size="18"><Download /></el-icon>
            <span class="update-dot" />
          </button>
        </el-tooltip>
        <el-tooltip content="外观主题" placement="right" effect="light">
          <button type="button" class="sidebar-action" @click="themeDialogVisible = true">
            <el-icon :size="18"><Brush /></el-icon>
          </button>
        </el-tooltip>
        <el-tooltip content="退出登录" placement="right" effect="light">
          <button type="button" class="sidebar-action is-danger" @click="onLogout">
            <el-icon :size="18"><SwitchButton /></el-icon>
          </button>
        </el-tooltip>
      </div>
    </aside>

    <main class="content">
      <router-view />
    </main>

    <!-- AI 助手：右侧全局可折叠面板 -->
    <AiAssistantPanel />

    <!-- 外观主题设置 -->
    <el-dialog
      v-model="themeDialogVisible"
      width="420"
      append-to-body
      align-center
    >
      <ThemePanel />
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.main-layout {
  display: flex;
  width: 100%;
  height: 100%;
  background: var(--app-shell-bg);
}
.sidebar {
  width: 80px;
  background: var(--app-sidebar-bg);
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 16px 0;
  color: var(--app-sidebar-text);
  backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));

  .user-info {
    display: flex;
    flex-direction: column;
    align-items: center;
    /* 容器外观由主题令牌决定：标准/玻璃下无额外容器，新拟态下为浮起卡片 */
    margin: var(--sidebar-user-margin);
    padding: var(--sidebar-user-padding);
    border-radius: var(--sidebar-user-radius);
    background: var(--sidebar-user-bg);
    box-shadow: var(--sidebar-user-shadow);
    transition:
      background var(--duration-fast) var(--ease-standard),
      box-shadow var(--duration-fast) var(--ease-standard);

    &.clickable {
      cursor: pointer;
      &:hover {
        background: var(--app-sidebar-hover-bg);
        box-shadow: var(--sidebar-user-hover-shadow);
      }
    }

    /* 昵称：独占一行居中 */
    .nickname {
      margin-top: 9px;
      max-width: 64px;
      text-align: center;
      font-size: 12px;
      font-weight: 500;
      color: var(--sidebar-user-name);
    }
  }

  .menu {
    flex: 1;
    display: flex;
    flex-direction: column;
    gap: 8px;
    width: 100%;

    .menu-item {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 4px;
      padding: 12px 0;
      cursor: pointer;
      font-size: 12px;
      color: var(--app-sidebar-text);
      transition:
        background var(--duration-fast) var(--ease-standard),
        color var(--duration-fast) var(--ease-standard);

      &:hover {
        background: var(--app-sidebar-hover-bg);
        color: var(--app-sidebar-text-active);
      }
      &.active {
        background: var(--app-sidebar-active-bg);
        color: var(--app-sidebar-text-active);
        border-right: 2px solid var(--app-sidebar-active-border);
      }

      /* 图标 + 未读角标 */
      .menu-icon {
        position: relative;
        display: inline-flex;
        align-items: center;
        justify-content: center;
      }

      .menu-badge {
        position: absolute;
        top: -6px;
        left: 12px;

        :deep(.el-badge__content) {
          position: static;
          transform: none;
          height: 15px;
          padding: 0 4px;
          font-size: 10px;
          line-height: 15px;
          border: 1.5px solid var(--app-sidebar-bg);
          background: var(--danger-color);
          color: #ffffff;
        }
      }
    }
  }

  .bottom {
    margin-top: auto;
    padding-top: 16px;
    width: 100%;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 8px;

    :deep(.el-tooltip__trigger) {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 40px;
      height: 40px;
    }
  }

  .sidebar-action {
    width: 40px;
    height: 40px;
    padding: 0;
    margin: 0;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    border: none;
    background: transparent;
    color: var(--app-sidebar-text);
    border-radius: var(--radius-full);
    cursor: pointer;
    transition:
      background var(--duration-fast) var(--ease-standard),
      color var(--duration-fast) var(--ease-standard);

    &:hover {
      background: var(--app-sidebar-hover-bg);
      color: var(--app-sidebar-text-active);
    }

    &.is-danger:hover {
      color: var(--danger-color);
      background: var(--danger-soft);
    }

    /* AI 助手入口：展开时保持高亮 */
    &.is-active {
      color: var(--accent-primary);
      background: var(--accent-primary-soft);
    }

    /* 版本更新入口：右下角红点提示 */
    &.is-update {
      position: relative;
      color: var(--accent-primary);
      background: var(--accent-primary-soft);
    }

    .update-dot {
      position: absolute;
      top: 8px;
      right: 9px;
      width: 8px;
      height: 8px;
      border-radius: var(--radius-full);
      background: var(--danger-color);
      border: 1.5px solid var(--app-shell-bg);
    }
  }
}
.content {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.account-info {
  padding: 4px 0;
  .account-nickname {
    font-weight: 500;
    color: var(--text-primary);
  }
  .account-id {
    font-size: 12px;
    color: var(--text-secondary);
  }
}
</style>