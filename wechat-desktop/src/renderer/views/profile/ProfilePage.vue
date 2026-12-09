<script setup lang="ts">
/**
 * 用户设置：修改昵称、绑定/解绑手机号、上传头像
 *
 * 手机号按需求只做判重（不校验验证码），格式与唯一性由服务端最终判定。
 */
import { onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { UploadFilled, Refresh } from '@element-plus/icons-vue';
import { getProfile, updateProfile, uploadAvatar, type UserProfile } from '@/api/user';
import { useUserStore } from '@/store/user';
import UserAvatar from '@/components/global/UserAvatar.vue';

const userStore = useUserStore();

const loading = ref(false);
const saving = ref(false);
const uploading = ref(false);

const profile = ref<UserProfile | null>(null);
const nickname = ref('');
const phone = ref('');

const originalPhone = ref<string | null>(null);

/** 头像预览：本地选择的临时地址 */
const avatarPreview = ref('');

onMounted(async () => {
  loading.value = true;
  try {
    const data = await getProfile();
    profile.value = data;
    nickname.value = data.nickname ?? '';
    phone.value = data.phone ?? '';
    originalPhone.value = data.phone ?? null;
  } catch {
    ElMessage.error('加载用户资料失败');
  } finally {
    loading.value = false;
  }
});

/** 选择本地图片：先本地预览，再上传 */
async function onPickAvatar(e: Event): Promise<void> {
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;

  if (!file.type.startsWith('image/')) {
    ElMessage.warning('请选择图片文件');
    return;
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('头像不能超过 5 MB');
    return;
  }

  uploading.value = true;
  try {
    const { avatar } = await uploadAvatar(file, file.name);
    avatarPreview.value = avatar;
    if (profile.value) profile.value.avatar = avatar;
    // 同步本地会话里的头像，避免下次登录前显示旧头像
    userStore.user = { ...(userStore.user as NonNullable<typeof userStore.user>), avatar };
    ElMessage.success('头像已更新');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '头像上传失败');
  } finally {
    uploading.value = false;
  }
}

async function onSave(): Promise<void> {
  const name = nickname.value.trim();
  const phoneValue = phone.value.trim();

  if (!name) {
    ElMessage.warning('昵称不能为空');
    return;
  }
  if (name.length > 20) {
    ElMessage.warning('昵称不能超过 20 个字符');
    return;
  }
  if (phoneValue && !/^1[3-9]\d{9}$/.test(phoneValue)) {
    ElMessage.warning('请输入正确的手机号');
    return;
  }

  saving.value = true;
  try {
    // 传空串表示解绑
    const data = await updateProfile({ nickname: name, phone: phoneValue });
    profile.value = data;
    nickname.value = data.nickname ?? '';
    phone.value = data.phone ?? '';
    originalPhone.value = data.phone ?? null;
    userStore.user = {
      ...(userStore.user as NonNullable<typeof userStore.user>),
      nickname: data.nickname,
      avatar: data.avatar,
    };
    ElMessage.success('资料已保存');
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '保存失败');
  } finally {
    saving.value = false;
  }
}

/** 解绑手机号 */
async function onUnbindPhone(): Promise<void> {
  phone.value = '';
  await onSave();
}
</script>

<template>
  <div class="profile-page" v-loading="loading">
    <div class="profile-card">
      <div class="card-title">个人资料</div>

      <!-- 头像 -->
      <div class="avatar-row">
        <div class="avatar-box">
          <UserAvatar
            :src="avatarPreview || profile?.avatar"
            :name="profile?.nickname || userStore.nickname"
            :seed="userStore.userId"
            :size="72"
          />
          <label class="avatar-upload" :class="{ disabled: uploading }">
            <el-icon><UploadFilled /></el-icon>
            <input type="file" accept="image/*" :disabled="uploading" @change="onPickAvatar" />
          </label>
        </div>
        <div class="avatar-meta">
          <div class="avatar-title">头像</div>
          <div class="avatar-hint">支持 PNG / JPG / GIF / WebP，不超过 5 MB</div>
          <el-button
            v-if="uploading"
            :icon="Refresh"
            size="small"
            text
            loading
          >
            上传中
          </el-button>
        </div>
      </div>

      <el-divider />

      <!-- 账号（只读） -->
      <div class="field-row">
        <span class="field-label">账号</span>
        <span class="field-value readonly">{{ profile?.account ?? '—' }}</span>
      </div>

      <!-- 昵称 -->
      <div class="field-row">
        <span class="field-label">昵称</span>
        <el-input
          v-model="nickname"
          placeholder="请输入昵称"
          maxlength="20"
          show-word-limit
          style="max-width: 320px"
        />
      </div>

      <!-- 手机号 -->
      <div class="field-row">
        <span class="field-label">手机号</span>
        <div class="phone-field">
          <el-input
            v-model="phone"
            placeholder="请输入手机号"
            maxlength="11"
            style="max-width: 320px"
          />
          <el-button
            v-if="originalPhone"
            text
            type="danger"
            @click="onUnbindPhone"
          >
            解绑
          </el-button>
        </div>
      </div>
      <div class="field-hint">
        手机号仅用于账号标识，绑定后不可用于登录；同一手机号不能被多个账号绑定。
      </div>

      <div class="actions">
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.profile-page {
  height: 100%;
  background: var(--bg-canvas);
  padding: var(--space-6);
  overflow-y: auto;
}
.profile-card {
  max-width: 640px;
  margin: 0 auto;
  padding: var(--space-6);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  box-shadow: var(--shadow-sm);
}
.card-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: var(--space-5);
}
.avatar-row {
  display: flex;
  align-items: center;
  gap: var(--space-4);
}
.avatar-box {
  position: relative;
  width: 72px;
  height: 72px;
  flex-shrink: 0;

  .avatar-upload {
    position: absolute;
    right: -4px;
    bottom: -4px;
    width: 26px;
    height: 26px;
    border-radius: 50%;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    background: var(--accent-primary);
    color: var(--accent-on-primary);
    cursor: pointer;
    box-shadow: var(--shadow-sm);
    font-size: 14px;

    input {
      display: none;
    }

    &.disabled {
      opacity: 0.6;
      cursor: not-allowed;
    }
  }
}
.avatar-meta {
  .avatar-title {
    font-size: 14px;
    font-weight: 500;
    color: var(--text-primary);
  }
  .avatar-hint {
    margin-top: 4px;
    font-size: 12px;
    color: var(--text-secondary);
  }
}
.field-row {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.field-label {
  width: 64px;
  flex-shrink: 0;
  font-size: 14px;
  color: var(--text-secondary);
}
.field-value {
  font-size: 14px;
  color: var(--text-primary);

  &.readonly {
    color: var(--text-secondary);
  }
}
.phone-field {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}
.field-hint {
  margin: calc(var(--space-2) * -1) 0 var(--space-4) 80px;
  font-size: 12px;
  color: var(--text-tertiary);
  line-height: 1.6;
}
.actions {
  margin-top: var(--space-5);
  display: flex;
  justify-content: flex-end;
}
</style>
