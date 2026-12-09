<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';
import { ElMessage } from 'element-plus';
import { Plus, Picture, VideoPlay, Delete } from '@element-plus/icons-vue';
import { useMomentStore } from '@/store/moment';
import { useUserStore } from '@/store/user';
import { useFriendStore } from '@/store/friend';
import { uploadMediaDirect } from '@/api/media';
import { guessMimeType } from '@/utils/mime';
import EmojiPicker from '@/components/chat/EmojiPicker.vue';
import UserMomentsDrawer from '@/components/moment/UserMomentsDrawer.vue';
import MomentItem from '@/components/moment/MomentItem.vue';
import MomentShareDialog from '@/components/moment/MomentShareDialog.vue';
import type {
  MomentInfo, MomentMediaUploadResult, MomentVisibility,
} from '@/api/moment';

const momentStore = useMomentStore();
const userStore = useUserStore();
const friendStore = useFriendStore();

/** 待发布的媒体（mediaId 为 media_asset 数字主键，后端未返回时为 null） */
interface UploadedMedia {
  mediaId: number | null;
  mediaType: 1 | 2;
  fileName: string;
  /** 本地预览地址（blob URL） */
  preview?: string;
}

const publishDialogVisible = ref(false);
const publishText = ref('');
const uploadedMedia = ref<UploadedMedia[]>([]);
const uploading = ref(false);
/** 可见范围 */
const visibility = ref<MomentVisibility>(1);
const audienceIds = ref<number[]>([]);
/** 表情面板 */
const emojiVisible = ref(false);
/** 某人的动态抽屉 */
const userMomentsVisible = ref(false);
const viewingUserId = ref<number | null>(null);
const viewingUserName = ref('');
const viewingUserAvatar = ref<string | undefined>();
/** 分享动态弹窗 */
const shareVisible = ref(false);
const shareMoment = ref<MomentInfo | null>(null);

onMounted(async () => {
  await Promise.all([
    momentStore.refresh(),
    // 作者昵称依赖本地好友列表，缺失时补拉一次
    friendStore.allFriends.length ? Promise.resolve() : friendStore.refresh(),
  ]);
});

function openPublishDialog(): void {
  publishText.value = '';
  releasePreviewUrls();
  uploadedMedia.value = [];
  visibility.value = 1;
  audienceIds.value = [];
  emojiVisible.value = false;
  publishDialogVisible.value = true;
}

/** 把选中的表情插入正文末尾 */
function insertEmoji(emoji: string): void {
  publishText.value += emoji;
}

/** 可见范围文案 */
const VISIBILITY_OPTIONS: { value: MomentVisibility; label: string; desc: string }[] = [
  { value: 1, label: '公开', desc: '所有好友可见' },
  { value: 2, label: '私密', desc: '仅自己可见' },
  { value: 3, label: '部分可见', desc: '仅选中的人可见' },
  { value: 4, label: '不给谁看', desc: '选中的好友不可见' },
];

/** 打开某人的动态 */
function openUserMoments(moment: MomentInfo): void {
  viewingUserId.value = moment.authorId;
  viewingUserName.value = authorName(moment);
  viewingUserAvatar.value = authorAvatarUrl(moment);
  userMomentsVisible.value = true;
}

/** 选择图片/视频并上传 */
async function onSelectMedia(type: 1 | 2): Promise<void> {
  if (uploadedMedia.value.length >= 9) {
    ElMessage.warning('最多 9 个媒体');
    return;
  }
  if (type === 2 && uploadedMedia.value.some((m) => m.mediaType === 2)) {
    ElMessage.warning('视频最多 1 个');
    return;
  }
  const filters = type === 1
    ? [{ name: '图片', extensions: ['jpg', 'jpeg', 'png', 'gif', 'webp'] }]
    : [{ name: '视频', extensions: ['mp4', 'mov', 'avi', 'mkv'] }];
  const paths = await window.wechat.file.select({ filters, multi: false });
  if (!paths || paths.length === 0) return;

  uploading.value = true;
  try {
    const path = paths[0];
    // 通过 IPC 读取文件并上传
    const base64 = await window.wechat.file.readAsBase64(path);
    const fileName = path.split(/[\\/]/).pop() || 'file';
    const blob = base64ToBlob(base64, guessMimeType(fileName));
    const result: MomentMediaUploadResult = await uploadMediaDirect(blob, 3, fileName); // bizType=3 动态媒体
    // 后端 moment_media.media_id 为 BIGINT，关联 media_asset 数字主键，
    // 需服务端在上传响应中返回 mediaId；缺失时不允许随动态发布。
    const mediaId = typeof result.mediaId === 'number' ? result.mediaId : null;
    uploadedMedia.value.push({
      mediaId,
      mediaType: type,
      fileName,
      preview: URL.createObjectURL(blob),
    });
    if (mediaId === null) {
      ElMessage.warning('服务端未返回媒体 ID（mediaId），该媒体暂时无法随动态发布');
    } else {
      ElMessage.success('上传成功');
    }
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '上传失败');
  } finally {
    uploading.value = false;
  }
}

function base64ToBlob(base64: string, mimeType?: string): Blob {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  // 带 MIME 类型上传，否则服务端只能记 application/octet-stream
  return new Blob([bytes], mimeType ? { type: mimeType } : undefined);
}

function removeMedia(idx: number): void {
  const item = uploadedMedia.value[idx];
  if (item?.preview) URL.revokeObjectURL(item.preview);
  uploadedMedia.value.splice(idx, 1);
}

/** 释放本地预览地址 */
function releasePreviewUrls(): void {
  uploadedMedia.value.forEach((m) => {
    if (m.preview) URL.revokeObjectURL(m.preview);
  });
  uploadedMedia.value = [];
}

async function onSubmitPublish(): Promise<void> {
  const text = publishText.value.trim();
  if (!text && uploadedMedia.value.length === 0) {
    ElMessage.warning('正文与媒体不能同时为空');
    return;
  }
  if (text.length > 1000) {
    ElMessage.warning('正文不能超过 1000 字');
    return;
  }
  // 缺少 mediaId 的媒体无法关联到 moment_media.media_id，禁止发布不完整的动态
  const pending = uploadedMedia.value.filter((m) => m.mediaId === null);
  if (pending.length > 0) {
    ElMessage.warning(`有 ${pending.length} 个媒体缺少服务端媒体 ID，无法发布，请移除后重试`);
    return;
  }
  // 部分可见 / 不给谁看必须选人
  if ((visibility.value === 3 || visibility.value === 4) && audienceIds.value.length === 0) {
    ElMessage.warning(visibility.value === 3 ? '请选择可见的好友' : '请选择不可见的好友');
    return;
  }
  const mediaIds = uploadedMedia.value.map((m) => m.mediaId as number);
  const mediaTypes = uploadedMedia.value.map((m) => m.mediaType);
  await momentStore.publish(
    text,
    mediaIds,
    mediaTypes,
    visibility.value,
    visibility.value === 3 || visibility.value === 4 ? audienceIds.value : undefined,
  );
  releasePreviewUrls();
  publishDialogVisible.value = false;
}

async function onMomentDeleted(id: number): Promise<void> {
  await momentStore.remove(id);
}

/** 点赞 / 评论 / 可见范围变化后同步列表数据 */
function onMomentUpdated(next: MomentInfo): void {
  const index = momentStore.list.findIndex((m) => m.id === next.id);
  if (index >= 0) momentStore.list.splice(index, 1, next);
}

function onShare(moment: MomentInfo): void {
  shareMoment.value = moment;
  shareVisible.value = true;
}

/** 作者昵称：优先后端返回，其次本地好友列表，最后回退到用户 ID */
function authorName(moment: MomentInfo): string {
  if (moment.authorNickname) return moment.authorNickname;
  if (moment.authorId === userStore.userId) return userStore.nickname || '我';
  const friend = friendStore.findFriend(moment.authorId);
  return friend?.nickname || `用户 #${moment.authorId}`;
}

/** 作者头像 */
function authorAvatarUrl(moment: MomentInfo): string | undefined {
  if (moment.authorAvatar) return moment.authorAvatar;
  if (moment.authorId === userStore.userId) return userStore.user?.avatar;
  return friendStore.findFriend(moment.authorId)?.avatar;
}

onBeforeUnmount(() => {
  releasePreviewUrls();
});
</script>

<template>
  <div class="moments-page">
    <div class="toolbar">
      <el-button type="primary" :icon="Plus" @click="openPublishDialog">发布动态</el-button>
    </div>

    <div v-loading="momentStore.loading" class="moment-list">
      <MomentItem
        v-for="m in momentStore.list"
        :key="m.id"
        :moment="m"
        @deleted="onMomentDeleted"
        @updated="onMomentUpdated"
        @share="onShare"
        @open-user="openUserMoments"
      />
      <el-empty v-if="!momentStore.loading && momentStore.list.length === 0" description="暂无动态" />
    </div>

    <div v-if="momentStore.hasMore" class="load-more">
      <el-button :loading="momentStore.loading" @click="momentStore.loadMore">加载更多</el-button>
    </div>

    <!-- 发布动态对话框 -->
    <el-dialog
      v-model="publishDialogVisible"
      title="发布动态"
      width="600"
      class="publish-dialog"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-input
        v-model="publishText"
        type="textarea"
        :rows="5"
        placeholder="分享此刻的想法..."
        maxlength="1000"
        show-word-limit
      />

      <!-- 表情入口：复用聊天里的表情面板 -->
      <div class="publish-tools">
        <div class="publish-tools-bar">
          <el-button text size="small" @click="emojiVisible = !emojiVisible">表情</el-button>
        </div>
        <EmojiPicker
          v-if="emojiVisible"
          visible
          @select="insertEmoji"
          @close="emojiVisible = false"
        />
      </div>

      <!-- 可见范围 -->
      <div class="visibility-block">
        <div class="visibility-title">谁可以看</div>
        <el-radio-group v-model="visibility" size="small">
          <el-radio v-for="opt in VISIBILITY_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </el-radio>
        </el-radio-group>
        <div class="visibility-desc">
          {{ VISIBILITY_OPTIONS.find((o) => o.value === visibility)?.desc }}
        </div>
        <!-- 部分可见 / 不给谁看：选择好友 -->
        <el-select
          v-if="visibility === 3 || visibility === 4"
          v-model="audienceIds"
          multiple
          filterable
          collapse-tags
          collapse-tags-tooltip
          size="small"
          class="audience-select"
          :placeholder="visibility === 3 ? '选择可见的好友' : '选择不可见的好友'"
        >
          <el-option
            v-for="f in friendStore.allFriends"
            :key="f.userId"
            :label="f.remark || f.nickname"
            :value="f.userId"
          />
        </el-select>
      </div>
      <!-- 媒体预览 -->
      <div v-if="uploadedMedia.length > 0" class="media-preview">
        <div v-for="(m, idx) in uploadedMedia" :key="idx" class="preview-item">
          <img v-if="m.preview" :src="m.preview" class="preview-img" alt="" />
          <div v-else class="preview-placeholder">
            <el-icon><VideoPlay /></el-icon>
          </div>
          <div class="preview-name ellipsis">{{ m.fileName }}</div>
          <el-button
            :icon="Delete"
            circle
            size="small"
            class="remove-btn"
            @click="removeMedia(idx)"
          />
        </div>
      </div>

      <div class="media-toolbar">
        <el-button :icon="Picture" :loading="uploading" @click="onSelectMedia(1)">图片</el-button>
        <el-button :icon="VideoPlay" :loading="uploading" @click="onSelectMedia(2)">视频</el-button>
        <span class="hint">最多 9 个图片或 1 个视频</span>
      </div>

      <template #footer>
        <el-button @click="publishDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="momentStore.publishing"
          @click="onSubmitPublish"
        >
          发布
        </el-button>
      </template>
    </el-dialog>

    <!-- 某人的动态主页 -->
    <UserMomentsDrawer
      v-model:visible="userMomentsVisible"
      :user-id="viewingUserId"
      :user-name="viewingUserName"
      :user-avatar="viewingUserAvatar"
    />

    <!-- 分享动态到聊天 -->
    <MomentShareDialog v-model:visible="shareVisible" :moment="shareMoment" />
  </div>
</template>

<style scoped lang="scss">
.moments-page {
  height: 100%;
  background: var(--bg-canvas);
  padding: var(--space-4) var(--space-6);
  overflow-y: auto;
}
.toolbar {
  margin-bottom: var(--space-4);
}
.moment-list {
  max-width: 640px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}
.moment-card {
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color-light);
  border-radius: var(--radius-lg);
  padding: var(--space-4);
  margin-bottom: var(--space-4);
  box-shadow: var(--shadow-sm);
  backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));
  -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(var(--glass-saturation));

  .moment-header {
    display: flex;
    align-items: center;
    gap: var(--space-3);
    margin-bottom: var(--space-3);
    .author {
      font-weight: 500;
      color: var(--text-primary);
    }
    .time {
      font-size: 12px;
      color: var(--text-secondary);
    }
  }
  .moment-text {
    color: var(--text-primary);
    line-height: 1.6;
    white-space: pre-wrap;
    word-break: break-word;
    margin-bottom: var(--space-3);
  }
  .moment-media {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: var(--space-2);

    .media-item {
      aspect-ratio: 1;
      background: var(--bg-surface-sunken);
      border-radius: var(--radius-sm);
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      color: var(--text-secondary);
      font-size: 12px;
      gap: var(--space-1);
      overflow: hidden;

      &.video {
        grid-column: span 3;
        aspect-ratio: 16 / 9;
      }

      .media-img,
      .media-video {
        width: 100%;
        height: 100%;
        object-fit: cover;
      }

      .media-video {
        background: var(--bg-surface-sunken);
      }

      .media-placeholder {
        width: 100%;
        height: 100%;
        display: flex;
        align-items: center;
        justify-content: center;
        font-size: 32px;
        color: var(--text-secondary);
      }

      .media-error {
        padding: var(--space-2);
        text-align: center;
        color: var(--text-secondary);
      }
    }
  }
}
.load-more {
  text-align: center;
  padding: var(--space-4);
}
.media-preview {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: var(--space-2);
  margin-top: var(--space-3);

  .preview-item {
    position: relative;
    aspect-ratio: 1;
    border-radius: var(--radius-sm);
    overflow: hidden;
    background: var(--bg-surface-sunken);

    .preview-img {
      width: 100%;
      height: 100%;
      object-fit: cover;
    }
    .preview-placeholder {
      width: 100%;
      height: 100%;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 32px;
      color: var(--text-secondary);
    }
    .preview-name {
      position: absolute;
      bottom: 0;
      left: 0;
      right: 0;
      // 遮罩层：半透明遮罩，用于保证文件名在图片之上可读
      background: var(--bg-overlay);
      color: var(--text-inverse);
      font-size: 11px;
      padding: 2px 4px;
    }
    .remove-btn {
      position: absolute;
      top: 4px;
      right: 4px;
      background: var(--bg-overlay);
      color: var(--text-inverse);
      border: none;
    }
  }
}
.media-toolbar {
  margin-top: var(--space-4);
  display: flex;
  align-items: center;
  gap: var(--space-3);
  .hint {
    font-size: 12px;
    color: var(--text-secondary);
  }
}

/* 发布弹窗：表情入口 */
.publish-tools {
  margin-top: var(--space-1);

  .publish-tools-bar {
    display: flex;
    justify-content: flex-end;
  }

  /* 表情面板改为脱离绝对定位、在文档流内展开，
     避免向上溢出弹窗遮挡标题 */
  :deep(.emoji-picker) {
    position: static;
    width: 100%;
    margin: var(--space-2) 0 0;
    box-shadow: none;
  }

  /* 面板高度收窄，展开时弹窗仍能容纳可见范围与发布按钮 */
  :deep(.picker-body) {
    max-height: 148px;
  }
}

/* 弹窗内容自适应滚动：表情面板展开后按钮仍可触达 */
.publish-dialog :deep(.el-dialog__body) {
  max-height: 62vh;
  overflow-y: auto;
}

/* 可见范围 */
.visibility-block {
  margin-top: var(--space-3);
  padding-top: var(--space-3);
  border-top: var(--border-width) solid var(--border-color-light);

  .visibility-title {
    font-size: 13px;
    color: var(--text-secondary);
    margin-bottom: var(--space-2);
  }

  .visibility-desc {
    margin-top: 4px;
    font-size: 12px;
    color: var(--text-tertiary);
  }

  .audience-select {
    margin-top: var(--space-2);
    width: 100%;
  }
}

/* 头像 / 昵称可点，进入该用户的动态主页 */
.moment-header {
  .clickable {
    cursor: pointer;
  }

  .author.clickable:hover {
    color: var(--accent-primary);
  }

  .vis-tag {
    margin-left: 6px;
    vertical-align: 1px;
  }
}
</style>
