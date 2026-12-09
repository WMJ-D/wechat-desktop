import { http } from '@/services/http';
import type { LoginData } from '@shared/types';

export interface RegisterParams {
  account: string;
  nickname: string;
  password: string;
  confirmPassword: string;
}

export function registerApi(params: RegisterParams): Promise<{ userId: number }> {
  return http.post('/auth/register', params);
}

export function loginApi(account: string, password: string): Promise<LoginData> {
  return http.post('/auth/login', { account, password });
}

export function logoutApi(): Promise<void> {
  return http.post('/auth/logout');
}