<script setup lang="ts">
/**
 * 呼叫按钮：发起语音/视频通话
 *
 * 供会话头部等位置复用，例如：
 * <CallLauncher :user-id="conv.targetId" :nickname="conv.targetName" call-type="VOICE" />
 * <CallLauncher :user-id="conv.targetId" :nickname="conv.targetName" call-type="VIDEO" />
 */
import { computed } from 'vue';
import { ElMessage } from 'element-plus';
import { Phone, VideoCamera } from '@element-plus/icons-vue';
import { callManager } from '@/services/call/CallManager';
import { useCallStore } from '@/store/call';
import type { CallType } from '@shared/types';

const props = withDefaults(
  defineProps<{
    /** 对方用户 ID */
    userId: number;
    /** 对方账号 */
    account?: string;
    /** 对方昵称 */
    nickname?: string;
    /** 对方头像 */
    avatar?: string;
    /** 通话类型 */
    callType?: CallType;
    /** 按钮尺寸 */
    size?: 'small' | 'default' | 'large';
    /** 是否禁用 */
    disabled?: boolean;
    /** 按钮文字（为空时只显示图标） */
    text?: string;
  }>(),
  {
    account: '',
    nickname: '',
    avatar: undefined,
    callType: 'VOICE',
    size: 'default',
    disabled: false,
    text: '',
  },
);

const emit = defineEmits<{
  (e: 'started', callId: string): void;
  (e: 'failed', reason: string): void;
}>();

const callStore = useCallStore();

/** 通话中禁止再次发起呼叫 */
const busy = computed(() => callStore.phase !== 'IDLE');

const icon = computed(() => (props.callType === 'VIDEO' ? VideoCamera : Phone));

const tip = computed(() => {
  const label = props.callType === 'VIDEO' ? '视频通话' : '语音通话';
  return busy.value ? '当前正在通话中' : label;
});

async function onClick(): Promise<void> {
  if (busy.value) {
    ElMessage.warning('当前正在通话中，无法发起新呼叫');
    emit('failed', '当前正在通话中');
    return;
  }
  try {
    const callId = await callManager.invite(
      {
        userId: props.userId,
        account: props.account,
        nickname: props.nickname,
        avatar: props.avatar,
      },
      props.callType,
    );
    emit('started', callId);
  } catch (e: unknown) {
    emit('failed', (e as Error).message);
  }
}
</script>

<template>
  <el-tooltip :content="tip" placement="bottom">
    <el-button
      :icon="icon"
      :size="size"
      :disabled="disabled || busy"
      :circle="!text"
      @click="onClick"
    >
      <span v-if="text">{{ text }}</span>
    </el-button>
  </el-tooltip>
</template>
