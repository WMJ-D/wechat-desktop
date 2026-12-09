<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { loginApi } from '@/api/auth';
import { useUserStore } from '@/store/user';

const router = useRouter();
const userStore = useUserStore();

const form = reactive({
  account: '',
  password: '',
});
const loading = ref(false);
const errorMsg = ref('');

async function onSubmit() {
  errorMsg.value = '';
  if (!form.account || !form.password) {
    errorMsg.value = '请输入账号和密码';
    return;
  }
  loading.value = true;
  try {
    const data = await loginApi(form.account, form.password);
    userStore.setSession(
      data.token,
      {
        userId: data.userId,
        account: data.account,
        nickname: data.nickname,
        avatar: data.avatar,
      },
      // 头像与 WebSocket 地址由 store 统一按后端基址改写
      data.wsUrl,
    );
    // 初始化本地数据库
    await window.wechat.db.init(data.userId);
    ElMessage.success('登录成功');
    void router.push({ name: 'Main' });
  } catch (e: unknown) {
    const err = e as { message?: string; code?: number };
    errorMsg.value = err.message || '登录失败';
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card">
      <h1 class="title">WeChat IM</h1>
      <p class="subtitle">即时通信 · 桌面版</p>

      <el-form class="form" @submit.prevent="onSubmit">
        <el-form-item>
          <el-input
            v-model="form.account"
            placeholder="账号（4~20 位字母、数字或下划线）"
            size="large"
            clearable
            autofocus
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="密码"
            size="large"
            show-password
            @keyup.enter="onSubmit"
          />
        </el-form-item>

        <div v-if="errorMsg" class="error">{{ errorMsg }}</div>

        <el-button
          type="primary"
          size="large"
          class="submit-btn"
          :loading="loading"
          @click="onSubmit"
        >
          登 录
        </el-button>

        <div class="footer">
          还没有账号？<router-link to="/register">立即注册</router-link>
        </div>
      </el-form>
    </div>
  </div>
</template>

<style scoped lang="scss">
@import './auth.scss';
</style>
