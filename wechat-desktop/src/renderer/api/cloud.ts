import { http } from '@/services/http';
import { API_BASE_URL } from '@/utils/apiUrl';

export interface CloudFileInfo {
  id: number;
  ownerId: number;
  fileName: string;
  fileSize: number;
  fileMd5?: string;
  uploadTime: number;
  sourceType: 1 | 2;
}

export interface CloudQuota {
  used: number;
  total: number;
}

export function listCloudFiles(beforeId?: number, limit = 50) {
  return http.get<CloudFileInfo[]>('/cloud-files', { beforeId, limit });
}

export function getQuota() {
  return http.get<CloudQuota>('/cloud-files/quota');
}

export function saveFromChat(messageId: number) {
  return http.post<{ fileId: number }>(`/cloud-files/save-from-chat?messageId=${messageId}`);
}

export function deleteCloudFile(id: number) {
  return http.delete(`/cloud-files/${id}`);
}

export function cloudFileDownloadUrl(id: number): string {
  return `${API_BASE_URL}/cloud-files/${id}/download`;
}