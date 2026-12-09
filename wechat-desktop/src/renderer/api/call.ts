import { http } from '@/services/http';
import type { CallRecord, CallRecordResult, CallRecordType } from '@shared/types';

/** 通话类型文案 */
export const CALL_TYPE_TEXT: Record<CallRecordType, string> = {
  1: '语音通话',
  2: '视频通话',
};

/** 通话结果文案（与后端 CallRecord 常量一一对应） */
export const CALL_RESULT_TEXT: Record<CallRecordResult, string> = {
  1: '已接通',
  2: '已拒绝',
  3: '已取消',
  4: '未接听',
  5: '忙线',
  6: '异常结束',
};

/** 我的通话记录（后端返回最近 100 条，含我作为主叫/被叫的记录） */
export function listCallRecords(): Promise<CallRecord[]> {
  return http.get<CallRecord[]>('/calls/records');
}

/** 通话类型文案 */
export function callTypeText(callType: number): string {
  return CALL_TYPE_TEXT[callType as CallRecordType] ?? '通话';
}

/** 通话结果文案 */
export function callResultText(callResult: number): string {
  return CALL_RESULT_TEXT[callResult as CallRecordResult] ?? '未知结果';
}

/** 时长格式化（秒 → mm:ss / h:mm:ss） */
export function formatCallDuration(seconds: number): string {
  const total = Math.max(0, Math.floor(seconds || 0));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const mm = m.toString().padStart(2, '0');
  const ss = s.toString().padStart(2, '0');
  return h > 0 ? `${h}:${mm}:${ss}` : `${mm}:${ss}`;
}

/**
 * 后端 LocalDateTime 序列化为 ISO 字符串（无时区，按本地时间解析），
 * 统一转换为毫秒时间戳。
 */
export function toTimestamp(value: string | number | null | undefined): number {
  if (typeof value === 'number') return value;
  if (!value) return 0;
  const normalized = value.includes('T') ? value : value.replace(' ', 'T');
  const ts = new Date(normalized).getTime();
  return Number.isNaN(ts) ? 0 : ts;
}
