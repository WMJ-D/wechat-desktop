<script setup lang="ts">
/**
 * 全局通话容器：呼出/来电振铃/通话中 界面
 * 所有通话动作（接听/拒绝/取消/挂断/静音/摄像头）均由 CallManager 真实执行，
 * 本组件只负责状态展示与用户交互。
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useCallStore } from '@/store/call';
import { callManager } from '@/services/call/CallManager';
import { Microphone, Mute, VideoCamera, VideoPause, Phone, Close } from '@element-plus/icons-vue';
import UserAvatar from '@/components/global/UserAvatar.vue';

const callStore = useCallStore();
const visible = computed(() => callStore.phase !== 'IDLE');

const remoteVideo = ref<HTMLVideoElement | null>(null);
const localVideo = ref<HTMLVideoElement | null>(null);

const phaseText = computed(() => {
  switch (callStore.phase) {
    case 'CALLING':
      return '正在呼叫...';
    case 'RINGING':
      return '来电';
    case 'CONNECTING':
      return '媒体连接中...';
    case 'IN_CALL':
      return callStore.formattedDuration;
    case 'RECONNECTING':
      return '网络异常，正在尝试恢复...';
    default:
      return '';
  }
});

/** 是否处于已应答（含媒体连接中）的通话阶段 */
const inCall = computed(
  () =>
    callStore.phase === 'CONNECTING' ||
    callStore.phase === 'IN_CALL' ||
    callStore.phase === 'RECONNECTING',
);

/** 远端/本地画面绑定 */
function applyStreams(): void {
  if (remoteVideo.value) {
    remoteVideo.value.srcObject = callManager.remoteMediaStream;
  }
  if (localVideo.value) {
    localVideo.value.srcObject = callManager.localMediaStream;
  }
}

let stopStreams: (() => void) | null = null;

onMounted(() => {
  stopStreams = callManager.onStreams(() => applyStreams());
});

onBeforeUnmount(() => {
  stopStreams?.();
  stopStreams = null;
});

// 视频区域随通话类型/阶段挂载，需在 DOM 更新后重新绑定媒体流
watch(
  () => [callStore.phase, callStore.callType],
  () => {
    void nextTick(applyStreams);
  },
);

function onAccept(): void {
  void callManager.accept();
}

function onReject(): void {
  callManager.reject();
}

function onHangup(): void {
  callManager.hangup();
}

function onToggleMute(): void {
  callManager.toggleMute();
}

function onToggleCamera(): void {
  callManager.toggleCamera();
}
</script>

<template>
  <teleport to="body">
    <transition name="call-fade">
      <div v-if="visible" class="call-overlay" :class="`phase-${callStore.phase.toLowerCase()}`">
        <div class="call-panel">
          <!-- 对方信息 -->
          <div class="peer-info">
            <UserAvatar
              :src="callStore.peer?.avatar"
              :name="callStore.peer?.nickname"
              :seed="callStore.peer?.userId"
              :size="80"
            />
            <div class="peer-name">{{ callStore.peer?.nickname || '未知联系人' }}</div>
            <div class="phase-text">{{ phaseText }}</div>
            <div v-if="callStore.remoteMuted" class="phase-text">对方已静音</div>
            <div v-if="callStore.remoteCameraOff" class="phase-text">对方已关闭摄像头</div>
            <div v-if="callStore.endReason" class="phase-text">{{ callStore.endReason }}</div>
          </div>

          <!-- 视频区域 -->
          <div v-if="callStore.callType === 'VIDEO'" class="video-area">
            <video ref="remoteVideo" autoplay playsinline class="remote-video" />
            <video ref="localVideo" autoplay playsinline muted class="local-video" />
          </div>

          <!-- 控制栏 -->
          <div class="control-bar">
            <!-- 被叫：接听 / 拒绝 -->
            <el-button
              v-if="callStore.phase === 'RINGING'"
              type="success"
              :icon="Phone"
              size="large"
              circle
              title="接听"
              @click="onAccept"
            />
            <el-button
              v-if="callStore.phase === 'RINGING'"
              type="danger"
              :icon="Close"
              size="large"
              circle
              title="拒绝"
              @click="onReject"
            />
            <!-- 主叫：取消呼叫 -->
            <el-button
              v-if="callStore.phase === 'CALLING'"
              type="danger"
              :icon="Close"
              size="large"
              circle
              title="取消"
              @click="onHangup"
            />
            <!-- 通话中：静音 / 摄像头 / 挂断 -->
            <el-button
              v-if="inCall"
              :type="callStore.muted ? 'danger' : 'info'"
              :icon="callStore.muted ? Mute : Microphone"
              size="large"
              circle
              :title="callStore.muted ? '取消静音' : '静音'"
              @click="onToggleMute"
            />
            <el-button
              v-if="inCall && callStore.callType === 'VIDEO'"
              :type="callStore.cameraOff ? 'danger' : 'info'"
              :icon="callStore.cameraOff ? VideoPause : VideoCamera"
              size="large"
              circle
              :title="callStore.cameraOff ? '开启摄像头' : '关闭摄像头'"
              @click="onToggleCamera"
            />
            <el-button
              v-if="inCall"
              type="danger"
              :icon="Close"
              size="large"
              circle
              title="挂断"
              @click="onHangup"
            />
          </div>
        </div>
      </div>
    </transition>
  </teleport>
</template>

<style scoped lang="scss">
.call-overlay {
  position: fixed;
  inset: 0;
  background: var(--call-overlay-bg);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 9999;
}
.call-panel {
  width: 480px;
  background: var(--call-panel-bg);
  border-radius: 16px;
  padding: 32px;
  color: var(--call-panel-text);
  text-align: center;
}
.peer-info {
  margin-bottom: 24px;
  .peer-name {
    font-size: 20px;
    font-weight: 500;
    margin-top: 12px;
  }
  .phase-text {
    font-size: 14px;
    color: var(--call-subtext);
    margin-top: 8px;
  }
}
.video-area {
  position: relative;
  width: 100%;
  height: 320px;
  background: var(--call-video-bg);
  border-radius: 8px;
  overflow: hidden;
  margin-bottom: 24px;

  .remote-video {
    width: 100%;
    height: 100%;
    object-fit: contain;
  }
  .local-video {
    position: absolute;
    right: 12px;
    bottom: 12px;
    width: 120px;
    height: 90px;
    border-radius: 6px;
    border: 2px solid var(--call-video-border);
    object-fit: cover;
  }
}
.control-bar {
  display: flex;
  justify-content: center;
  gap: 16px;
}
</style>
