<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import {
  Upload, Download, Delete, Document, Refresh,
} from '@element-plus/icons-vue';
import { useCloudStore, formatSize } from '@/store/cloud';
import { uploadMediaDirect } from '@/api/media';
import { cloudFileDownloadUrl } from '@/api/cloud';
import { useTransferStore } from '@/store/transfer';
import { showDangerConfirm } from '@/utils/dialog';
import { guessMimeType } from '@/utils/mime';
import type { CloudFileInfo } from '@/api/cloud';
import { v4 as uuidv4 } from 'uuid';

const cloudStore = useCloudStore();
const transferStore = useTransferStore();
const uploading = ref(false);

onMounted(async () => {
  await cloudStore.refresh();
});

const quotaStatus = computed(() => {
  const pct = cloudStore.quotaPercent;
  if (pct >= 90) return 'exception';
  if (pct >= 70) return 'warning';
  return 'success';
});

/** 选择文件上传 */
async function onSelectUpload(): Promise<void> {
  const paths = await window.wechat.file.select({ multi: true });
  if (!paths || paths.length === 0) return;
  for (const path of paths) {
    await uploadSingleFile(path);
  }
}

/** 单文件上传（带进度） */
async function uploadSingleFile(filePath: string): Promise<void> {
  const fileName = filePath.split(/[\\/]/).pop() || 'file';
  const taskId = uuidv4();
  let stat: { size: number; isFile: boolean; mtime: number };
  try {
    stat = await window.wechat.file.stat(filePath);
  } catch {
    ElMessage.error(`读取文件失败: ${fileName}`);
    return;
  }
  if (!stat.isFile) {
    ElMessage.warning(`${fileName} 不是文件`);
    return;
  }
  // 配额预校验（前端）
  if (cloudStore.quota.used + stat.size > cloudStore.quota.total) {
    ElMessage.error(`云端空间不足，无法上传 ${fileName}`);
    return;
  }

  transferStore.add({
    id: taskId,
    fileName,
    total: stat.size,
    status: 'RUNNING',
  });
  transferStore.update(taskId, { loaded: 0 });

  try {
    const base64 = await window.wechat.file.readAsBase64(filePath);
    // 带 MIME 类型上传，否则服务端只能记 application/octet-stream
    const blob = base64ToBlob(base64, guessMimeType(fileName));
    transferStore.update(taskId, { loaded: stat.size / 2 });
    const result = await uploadMediaDirect(blob, 2, fileName); // bizType=2 云文件
    transferStore.update(taskId, { loaded: stat.size, status: 'SUCCESS' });
    ElMessage.success(`${fileName} 上传成功`);
    await cloudStore.refresh(); // 刷新列表与配额
  } catch (e: unknown) {
    const err = e as Error;
    transferStore.update(taskId, {
      status: 'FAILED',
      errorMsg: err.message || '上传失败',
      retryFn: () => uploadSingleFile(filePath),
    });
  }
}

function base64ToBlob(base64: string, mimeType?: string): Blob {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return new Blob([bytes], mimeType ? { type: mimeType } : undefined);
}

/** 下载 */
async function onDownload(file: CloudFileInfo): Promise<void> {
  const savePath = await window.wechat.file.save(file.fileName);
  if (!savePath) return;

  const taskId = uuidv4();
  transferStore.add({
    id: taskId,
    fileName: file.fileName,
    total: file.fileSize,
    status: 'RUNNING',
  });
  try {
    // 通过浏览器原生下载（带 token 由 cookie/query 传递）
    const url = cloudFileDownloadUrl(file.id);
    // 使用 Electron IPC 下载（含鉴权头）
    // 简化：使用 <a> 标签触发下载，浏览器自动处理
    const a = document.createElement('a');
    a.href = url;
    a.download = file.fileName;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    transferStore.update(taskId, { loaded: file.fileSize, status: 'SUCCESS' });
    ElMessage.success(`下载已开始: ${file.fileName}`);
  } catch (e: unknown) {
    transferStore.update(taskId, {
      status: 'FAILED',
      errorMsg: (e as Error).message || '下载失败',
    });
  }
}

/** 删除 */
async function onDelete(file: CloudFileInfo): Promise<void> {
  const ok = await showDangerConfirm(
    '删除文件',
    `确定删除 "${file.fileName}" 吗？删除后无法恢复，释放的配额可继续使用。`,
  );
  if (!ok) return;
  await cloudStore.remove(file.id);
}

function formatTime(ts: number): string {
  return new Date(ts).toLocaleString('zh-CN');
}

function getFileIcon(fileName: string): string {
  const ext = fileName.split('.').pop()?.toLowerCase() || '';
  if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'].includes(ext)) return 'image';
  if (['mp4', 'mov', 'avi', 'mkv'].includes(ext)) return 'video';
  if (['mp3', 'wav', 'flac', 'm4a'].includes(ext)) return 'audio';
  if (['zip', 'rar', '7z', 'tar', 'gz'].includes(ext)) return 'zip';
  if (['pdf', 'doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'txt', 'md'].includes(ext)) {
    return 'doc';
  }
  return 'file';
}
</script>

<template>
  <div class="cloud-page">
    <!-- 配额卡片 -->
    <el-card class="quota-card" shadow="never">
      <div class="quota-info">
        <div class="quota-text">
          <span class="label">云空间</span>
          <span class="value">{{ cloudStore.quotaText }}</span>
          <span class="percent">({{ cloudStore.quotaPercent }}%)</span>
        </div>
        <el-progress
          :percentage="cloudStore.quotaPercent"
          :status="quotaStatus"
          :stroke-width="12"
          style="flex: 1; max-width: 400px"
        />
        <el-button :icon="Refresh" circle @click="cloudStore.refresh" />
      </div>
    </el-card>

    <!-- 工具栏 -->
    <div class="toolbar">
      <el-button type="primary" :icon="Upload" :loading="uploading" @click="onSelectUpload">
        上传文件
      </el-button>
      <span class="hint">支持任意格式，单文件 ≤ 100 MB</span>
    </div>

    <!-- 文件列表 -->
    <el-table
      v-loading="cloudStore.loading"
      :data="cloudStore.files"
      style="width: 100%"
      empty-text="暂无文件"
    >
      <el-table-column label="文件名" min-width="240">
        <template #default="{ row }">
          <div class="file-cell">
            <el-icon class="file-icon"><Document /></el-icon>
            <span>{{ row.fileName }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="大小" width="120">
        <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
      </el-table-column>
      <el-table-column label="来源" width="100">
        <template #default="{ row }">
          <el-tag
            :type="row.sourceType === 1 ? 'primary' : row.sourceType === 3 ? 'warning' : 'success'"
            size="small"
          >
            {{ row.sourceType === 1 ? '本地上传' : row.sourceType === 3 ? '动态' : '聊天转存' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="上传时间" width="180">
        <template #default="{ row }">{{ formatTime(row.uploadTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button :icon="Download" text size="small" @click="onDownload(row)">下载</el-button>
          <el-button
            :icon="Delete"
            text
            size="small"
            type="danger"
            @click="onDelete(row)"
          >
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div v-if="cloudStore.hasMore" class="load-more">
      <el-button :loading="cloudStore.loading" @click="cloudStore.loadMore">加载更多</el-button>
    </div>
  </div>
</template>

<style scoped lang="scss">
.cloud-page {
  height: 100%;
  background: var(--bg-canvas);
  padding: var(--space-4) var(--space-6);
  overflow-y: auto;
}
.quota-card {
  margin-bottom: var(--space-4);
  background: linear-gradient(135deg, var(--accent-primary), var(--accent-primary-active));
  color: var(--text-inverse);
  border: var(--border-width) solid var(--border-color-light);
  border-radius: var(--radius-lg);
  box-shadow: var(--shadow-sm);

  :deep(.el-card__body) {
    padding: var(--space-4) var(--space-5);
  }

  // 进度百分比落在品牌渐变之上，需强制反色文字以保证可读性
  :deep(.el-progress__text) {
    color: var(--text-inverse);
  }

  .quota-info {
    display: flex;
    align-items: center;
    gap: var(--space-4);
  }
  .quota-text {
    display: flex;
    flex-direction: column;
    min-width: 160px;

    .label {
      font-size: 12px;
      opacity: 0.9;
    }
    .value {
      font-size: 18px;
      font-weight: 500;
      margin-top: var(--space-1);
    }
    .percent {
      font-size: 12px;
      opacity: 0.85;
    }
  }
}
.toolbar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
  .hint {
    color: var(--text-secondary);
    font-size: 13px;
  }
}
.file-cell {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  .file-icon {
    color: var(--accent-primary);
    font-size: 18px;
  }
}
.load-more {
  text-align: center;
  padding: var(--space-4);
}
</style>