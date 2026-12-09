import axios, { type AxiosInstance, type AxiosRequestConfig, type AxiosResponse } from 'axios';
import type { ApiResponse } from '@shared/types';
import { useUserStore } from '@/store/user';
import { router } from '@/router';
import { showError } from '@/utils/dialog';
import { API_BASE_URL } from '@/utils/apiUrl';

export { API_BASE_URL };

const instance: AxiosInstance = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' },
});

// 请求拦截：自动携带 JWT
instance.interceptors.request.use((config) => {
  const userStore = useUserStore();
  if (userStore.token) {
    config.headers.Authorization = `Bearer ${userStore.token}`;
  }
  return config;
});

// 响应拦截：统一处理业务错误与 401
instance.interceptors.response.use(
  (response: AxiosResponse<ApiResponse>) => {
    const body = response.data;
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 200) {
        return response;
      }
      // 401 类：登录失效
      if (body.code === 401 || body.code === 1006 || body.code === 1007) {
        const userStore = useUserStore();
        userStore.clearSession();
        void router.push({ name: 'Login' });
      }
      const err = new Error(body.message || '请求失败') as Error & {
        code?: number;
        data?: unknown;
      };
      err.code = body.code;
      err.data = body.data;
      return Promise.reject(err);
    }
    return response;
  },
  (error) => {
    if (error.response?.status === 401) {
      const userStore = useUserStore();
      userStore.clearSession();
      void router.push({ name: 'Login' });
    }
    const msg = error.response?.data?.message || error.message || '网络异常';
    if (!error.config?.silent) {
      showError(msg);
    }
    return Promise.reject(error);
  },
);

/** 提取 data 字段的便捷方法 */
export async function request<T = unknown>(config: AxiosRequestConfig): Promise<T> {
  const resp = await instance.request<ApiResponse<T>>(config);
  return resp.data.data;
}

export const http = {
  get: <T = unknown>(url: string, params?: Record<string, unknown>) =>
    request<T>({ method: 'GET', url, params }),
  post: <T = unknown>(url: string, data?: unknown) => request<T>({ method: 'POST', url, data }),
  put: <T = unknown>(url: string, data?: unknown) => request<T>({ method: 'PUT', url, data }),
  delete: <T = unknown>(url: string) => request<T>({ method: 'DELETE', url }),
  upload: <T = unknown>(
    url: string,
    formData: FormData,
    onProgress?: (pct: number) => void,
  ) =>
    request<T>({
      method: 'POST',
      url,
      data: formData,
      headers: { 'Content-Type': 'multipart/form-data' },
      // 上传/下载不适用普通请求的短超时：大文件传输可能远超 15 秒
      timeout: 0,
      onUploadProgress: (e) => {
        if (onProgress && e.total) {
          onProgress(Math.round((e.loaded / e.total) * 100));
        }
      },
    }),
  download: async (
    url: string,
    onProgress?: (pct: number) => void,
  ): Promise<Blob> => {
    const resp = await instance.get<Blob>(url, {
      responseType: 'blob',
      timeout: 0,
      onDownloadProgress: (e) => {
        if (onProgress && e.total) {
          onProgress(Math.round((e.loaded / e.total) * 100));
        }
      },
    });
    return resp.data;
  },
};

export default instance;