<script setup lang="ts">
/**
 * 消息内媒体：图片/视频/表情自动展示，普通文件保留下载入口。
 * 下载接口需要 Authorization，因此走 api/media.downloadMedia 转成本地 Blob URL。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { Document, Download, Refresh } from '@element-plus/icons-vue';
import { downloadMedia, triggerBlobDownload } from '@/api/media';
import { formatSize } from '@/store/cloud';
import { GENERIC_MIME, guessMimeType, isGenericMime } from '@/utils/mime';
import type { LocalMessage } from '@shared/types';

const props = defineProps<{
  msg: LocalMessage;
  /** 图片在气泡内的对齐方式：自己发送的靠右，收到的靠左 */
  align?: 'start' | 'end';
}>();

const alignClass = computed(() => (props.align === 'end' ? 'media-align-end' : ''));

const downloading = ref(false);
const downloadProgress = ref(0);
const downloadError = ref('');
const previewLoading = ref(false);
const previewProgress = ref(0);
const previewUrl = ref('');
const previewError = ref('');
/** 媒体解码失败（类型与内容不符、文件损坏等）：需要明确提示，而不是留一个无解释的黑框 */
const decodeError = ref('');

const fileId = computed(() => props.msg.mediaInfo?.fileId ?? props.msg.mediaRemoteId ?? '');
const fileName = computed(
  () => props.msg.mediaInfo?.fileName ?? props.msg.content ?? '未知文件',
);
const fileSize = computed(() => props.msg.mediaInfo?.fileSize ?? 0);
const isVideo = computed(() => props.msg.msgType === 'VIDEO');
const isVoice = computed(() => props.msg.msgType === 'VOICE');
const isEmoji = computed(() => props.msg.msgType === 'EMOJI');

/**
 * 无素材的表情消息：内置表情本身就是 Unicode 字符，
 * 没有媒体文件时直接显示字符，不能走图片下载分支（否则会显示「内容暂不可用」）。
 */
const emojiText = computed(() => {
  if (!isEmoji.value) return '';
  if (fileId.value) return '';
  return props.msg.content ?? '';
});

const isImage = computed(() => {
  if (isEmoji.value) return true;
  const mime = (props.msg.mediaInfo?.mimeType ?? '').toLowerCase();
  if (!isGenericMime(mime) && mime.startsWith('image/')) return true;
  return guessMimeType(fileName.value).startsWith('image/');
});

const autoPreview = computed(() => {
  if (emojiText.value) return false;
  return isVideo.value || isImage.value || isVoice.value;
});

function typedBlob(blob: Blob): Blob {
  const mime = resolveMime(blob);
  if (!mime || blob.type === mime) return blob;
  return new Blob([blob], { type: mime });
}

/**
 * 解析用于预览的 MIME 类型。
 * <img> 会自行嗅探字节，但 <video>/<audio> 依赖类型才能选解码器，
 * 因此优先按扩展名推断；服务端存下的类型只在明确时采用
 * （历史数据普遍是 application/octet-stream，直接沿用会导致音视频无法解码）。
 */
function resolveMime(blob: Blob): string {
  const guessed = guessMimeType(fileName.value);
  if (guessed !== GENERIC_MIME) return guessed;
  const stored = props.msg.mediaInfo?.mimeType ?? '';
  if (!isGenericMime(stored)) return stored;
  if (!isGenericMime(blob.type)) return blob.type;
  return guessed;
}

function revokePreview(): void {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value);
    previewUrl.value = '';
  }
}

async function loadPreview(): Promise<void> {
  if (!autoPreview.value) return;
  if (!fileId.value) {
    previewError.value = '内容暂不可用';
    return;
  }
  previewLoading.value = true;
  previewProgress.value = 0;
  previewError.value = '';
  decodeError.value = '';
  try {
    const blob = await downloadMedia(fileId.value, (pct) => {
      previewProgress.value = pct;
    });
    revokePreview();
    previewUrl.value = URL.createObjectURL(typedBlob(blob));
  } catch (e: unknown) {
    previewError.value = (e as Error).message || '内容暂不可用';
  } finally {
    previewLoading.value = false;
  }
}

/** 媒体元素解码失败：提示用户可下载原件，而不是留一个空白播放器 */
function onMediaError(): void {
  decodeError.value = '媒体无法播放，可下载后查看';
}

async function onDownload(): Promise<void> {
  if (!fileId.value) {
    downloadError.value = '内容暂不可用';
    return;
  }
  downloading.value = true;
  downloadProgress.value = 0;
  downloadError.value = '';
  try {
    const blob = await downloadMedia(fileId.value, (pct) => {
      downloadProgress.value = pct;
    });
    triggerBlobDownload(blob, fileName.value);
  } catch (e: unknown) {
    downloadError.value = (e as Error).message || '下载失败，请重试';
  } finally {
    downloading.value = false;
  }
}

onMounted(() => {
  void loadPreview();
});

watch(fileId, () => {
  void loadPreview();
});

onBeforeUnmount(() => {
  revokePreview();
});
</script>

<template>
  <!-- 无素材的表情：直接展示表情字符 -->
  <div v-if="emojiText" class="media-emoji">{{ emojiText }}</div>

  <!-- 图片 / 表情：进入会话即展示，点击可放大预览；悬停可下载原图 -->
  <div v-else-if="isImage" class="media-image" :class="alignClass">
    <el-image
      v-if="previewUrl && !decodeError"
      :src="previewUrl"
      :preview-src-list="[previewUrl]"
      :alt="fileName"
      class="image-preview"
      fit="contain"
      preview-teleported
      hide-on-click-modal
      @error="onMediaError"
    />
    <div v-else-if="previewLoading" class="media-loading">图片加载中 {{ previewProgress }}%</div>
    <div v-else class="media-error">
      {{ decodeError || previewError || downloadError || '内容暂不可用' }}
      <el-button v-if="decodeError && fileId" :icon="Download" size="small" text @click="onDownload">
        下载
      </el-button>
      <el-button v-else-if="fileId" :icon="Refresh" size="small" text @click="loadPreview">重试</el-button>
    </div>
    <el-button
      v-if="fileId && previewUrl && !decodeError"
      class="media-download"
      :icon="Download"
      circle
      size="small"
      :loading="downloading"
      title="下载图片"
      @click.stop="onDownload"
    />
  </div>

  <!-- 视频：进入会话即展示播放器 -->
  <div v-else-if="isVideo" class="media-video">
    <video
      v-if="previewUrl && !decodeError"
      :src="previewUrl"
      class="video-player"
      controls
      preload="metadata"
      @error="onMediaError"
    />
    <div v-else-if="previewLoading" class="media-loading">视频加载中 {{ previewProgress }}%</div>
    <div v-else class="media-error">
      {{ decodeError || previewError || downloadError || '内容暂不可用' }}
      <el-button v-if="decodeError && fileId" :icon="Download" size="small" text @click="onDownload">
        下载
      </el-button>
      <el-button v-else-if="fileId" :icon="Refresh" size="small" text @click="loadPreview">重试</el-button>
    </div>
  </div>

  <!-- 语音：进入会话即可播放 -->
  <div v-else-if="isVoice" class="media-voice">
    <audio
      v-if="previewUrl && !decodeError"
      :src="previewUrl"
      controls
      preload="metadata"
      @error="onMediaError"
    />
    <div v-else-if="previewLoading" class="media-loading">语音加载中 {{ previewProgress }}%</div>
    <div v-else class="media-error">
      {{ decodeError || previewError || downloadError || '内容暂不可用' }}
      <el-button v-if="decodeError && fileId" :icon="Download" size="small" text @click="onDownload">
        下载
      </el-button>
      <el-button v-else-if="fileId" :icon="Refresh" size="small" text @click="loadPreview">重试</el-button>
    </div>
  </div>

  <!-- 普通文件：图标 + 下载 -->
  <template v-else>
    <div class="media-file">
      <el-icon class="file-icon"><Document /></el-icon>
      <div class="file-meta">
        <div class="file-name ellipsis" :title="fileName">{{ fileName }}</div>
        <div class="file-size">
          {{ fileSize > 0 ? formatSize(fileSize) : '大小未知' }}
        </div>
      </div>
      <el-progress
        v-if="downloading"
        type="circle"
        :width="30"
        :percentage="downloadProgress"
      />
      <el-button
        v-else
        :icon="Download"
        text
        circle
        title="下载文件"
        @click="onDownload"
      />
    </div>
    <div v-if="downloadError" class="media-error">{{ downloadError }}</div>
  </template>
</template>

<style scoped lang="scss">
.media-file {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  width: fit-content;
  min-width: 160px;
  max-width: 280px;

  .file-icon {
    font-size: 26px;
    color: var(--accent-primary);
    flex-shrink: 0;
  }
  .file-meta {
    flex: 1;
    min-width: 0;
  }
  .file-name {
    font-size: 13px;
    color: var(--text-primary);
  }
  .file-size {
    font-size: 11px;
    color: var(--text-tertiary);
    margin-top: 2px;
  }
}

.media-image {
  /* 图片宽度跟随内容，左右对齐由消息气泡根据收发方统一控制 */
  display: flex;
  justify-content: flex-start;
  width: fit-content;
  max-width: min(280px, 100%);
  position: relative;

  .image-preview {
    display: block;
    width: fit-content;
    max-width: min(280px, 100%);
    max-height: 320px;
    border-radius: var(--radius-md);
    background: var(--bg-disabled);
    overflow: hidden;
    /* 点击可放大预览 */
    cursor: zoom-in;
  }

  &.media-align-end {
    justify-content: flex-end;
  }

  /* 悬停显示下载按钮 */
  .media-download {
    position: absolute;
    top: 6px;
    right: 6px;
    opacity: 0;
    transition: opacity 0.15s ease;
    background: rgba(0, 0, 0, 0.45);
    border: none;
    color: #fff;

    &:hover {
      background: rgba(0, 0, 0, 0.65);
      color: #fff;
    }
  }

  &:hover .media-download {
    opacity: 1;
  }
}

/* 内置表情：大字号直接展示字符 */
.media-emoji {
  font-size: 36px;
  line-height: 1.2;
  user-select: none;
}

.media-video {
  .video-player {
    display: block;
    width: min(280px, 100%);
    max-height: 240px;
    border-radius: var(--radius-md);
    background: var(--bg-disabled);
  }
}

.media-voice {
  audio {
    width: min(240px, 100%);
    height: 36px;
  }
}

.media-loading,
.media-error {
  margin-top: var(--space-1);
  font-size: 12px;
  color: var(--text-secondary);
  display: flex;
  align-items: center;
  gap: 4px;
}

.media-error {
  color: var(--danger-color);
}
</style>
