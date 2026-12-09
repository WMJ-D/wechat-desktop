<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { registerApi } from '@/api/auth';

const router = useRouter();
const form = reactive({
  account: '',
  nickname: '',
  password: '',
  confirmPassword: '',
});
const loading = ref(false);
const errorMsg = ref('');

function validate(): string | null {
  if (!/^[a-zA-Z0-9_]{4,20}$/.test(form.account)) {
    return '账号需为 4~20 位字母、数字或下划线';
  }
  if (!form.nickname || form.nickname.length > 20) {
    return '昵称需为 1~20 个字符';
  }
  if (!/^(?=.*[a-zA-Z])(?=.*\d).{8,32}$/.test(form.password)) {
    return '密码需 8~32 位且同时包含字母和数字';
  }
  if (form.password !== form.confirmPassword) {
    return '两次密码不一致';
  }
  return null;
}

async function onSubmit() {
  errorMsg.value = '';
  const err = validate();
  if (err) {
    errorMsg.value = err;
    return;
  }
  loading.value = true;
  try {
    await registerApi({ ...form });
    ElMessage.success('注册成功，请登录');
    void router.push({ name: 'Login' });
  } catch (e: unknown) {
    const err = e as { message?: string };
    errorMsg.value = err.message || '注册失败';
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-card">
      <h1 class="title">注册账号</h1>
      <p class="subtitle">创建您的 WeChat IM 账号</p>

      <el-form class="form" @submit.prevent="onSubmit">
        <el-form-item>
          <el-input v-model="form.account" placeholder="账号（4~20 位字母、数字或下划线）" size="large" />
        </el-form-item>
        <el-form-item>
          <el-input v-model="form.nickname" placeholder="昵称（1~20 字符）" size="large" />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="密码（8~32 位，含字母+数字）"
            size="large"
            show-password
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.confirmPassword"
            type="password"
            placeholder="确认密码"
            size="large"
            show-password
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
          注 册
        </el-button>

        <div class="footer">
          已有账号？<router-link to="/login">立即登录</router-link>
        </div>
      </el-form>
    </div>
  </div>
</template>

<style scoped lang="scss">
@import './auth.scss';
</style>