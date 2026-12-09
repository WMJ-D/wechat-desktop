<script setup lang="ts">
/**
 * 单条动态卡片：作者信息、正文、媒体、点赞 / 评论 / 分享、发布后改可见范围。
 * 动态列表页、个人动态抽屉、聊天中的动态详情弹窗共用。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import {
  ChatDotRound, Close, Delete, Download, Picture, Share, Star, VideoPlay, View,
} from '@element-plus/icons-vue';
import {
  addMomentComment, listMomentComments, toggleMomentLike, updateMomentVisibility,
  type MomentCommentInfo, type MomentInfo, type MomentMediaInfo, type MomentVisibility,
} from '@/api/moment';
import { downloadMedia, triggerBlobDownload } from '@/api/media';
import { useFriendStore } from '@/store/friend';
import { useUserStore } from '@/store/user';
import { showDangerConfirm } from '@/utils/dialog';
import { guessMimeType } from '@/utils/mime';
import UserAvatar from '@/components/global/UserAvatar.vue';
import EmojiPicker from '@/components/chat/EmojiPicker.vue';

const props = withDefaults(defineProps<{
  moment: MomentInfo;
  /** 抽屉等窄容器下的紧凑排版 */
  compact?: boolean;
  /** 打开时展开评论（详情弹窗） */
  defaultCommentsOpen?: boolean;
  /** 是否显示「查看详情」入口（聊天卡片用不到，列表页可跳详情） */
  clickableDetail?: boolean;
}>(), {
  compact: false,
  defaultCommentsOpen: false,
  clickableDetail: false,
});

const emit = defineEmits<{
  (e: 'deleted', id: number): void;
  (e: 'updated', moment: MomentInfo): void;
  (e: 'share', moment: MomentInfo): void;
  (e: 'open-user', moment: MomentInfo): void;
  (e: 'open-detail', moment: MomentInfo): void;
}>();

const friendStore = useFriendStore();
const userStore = useUserStore();

const data = ref<MomentInfo>({ ...props.moment });
watch(
  () => props.moment,
  (v) => { data.value = { ...v, comments: v.comments ? [...v.comments] : [] }; },
  { deep: true },
);

/** 媒体加载状态：mediaId → blob 地址 / 加载中 / 失败 */
interface MediaState { url?: string; loading?: boolean; error?: boolean }
const mediaStates = ref<Record<number, MediaState>>({});

const authorName = computed(() => {
  if (data.value.authorId === userStore.userId) {
    return data.value.authorNickname || userStore.nickname || '我';
  }
  if (data.value.authorNickname) return data.value.authorNickname;
  const friend = friendStore.findFriend(data.value.authorId);
  return friend?.remark || friend?.nickname || `用户 #${data.value.authorId}`;
});

const authorAvatar = computed(() => {
  if (data.value.authorAvatar) return data.value.authorAvatar;
  if (data.value.authorId === userStore.userId) return userStore.user?.avatar;
  return friendStore.findFriend(data.value.authorId)?.avatar;
});

const isAuthor = computed(() => data.value.authorId === userStore.userId);
const images = computed(() => (data.value.mediaList ?? []).filter((m) => m.mediaType !== 2));
const videos = computed(() => (data.value.mediaList ?? []).filter((m) => m.mediaType === 2));

/** 预览用的图片地址列表（el-image 大图轮播） */
const imagePreviewUrls = computed(() =>
  images.value.map((m) => mediaStates.value[m.mediaId]?.url).filter(Boolean) as string[],
);

function formatTime(ts: number | string): string {
  const time = typeof ts === 'number' ? ts : new Date(ts).getTime();
  if (!time) return '';
  const diff = Date.now() - time;
  if (diff < 60_000) return '刚刚';
  if (diff < 3600_000) return `${Math.floor(diff / 60_000)} 分钟前`;
  if (diff < 86400_000) return `${Math.floor(diff / 3600_000)} 小时前`;
  return new Date(time).toLocaleString('zh-CN');
}

async function loadMedia(): Promise<void> {
  for (const media of data.value.mediaList ?? []) {
    if (!media.fileUuid || mediaStates.value[media.mediaId]?.url) continue;
    mediaStates.value[media.mediaId] = { loading: true };
    try {
      const blob = await downloadMedia(media.fileUuid);
      const mime = guessMimeType(media.fileName ?? media.fileUuid);
      const typed = blob.type === mime ? blob : new Blob([blob], { type: mime });
      mediaStates.value[media.mediaId] = { url: URL.createObjectURL(typed) };
    } catch {
      mediaStates.value[media.mediaId] = { error: true };
    }
  }
}

watch(() => data.value.mediaList, () => { void loadMedia(); }, { immediate: true, deep: true });

onBeforeUnmount(() => {
  Object.values(mediaStates.value).forEach((s) => { if (s.url) URL.revokeObjectURL(s.url); });
  mediaStates.value = {};
});

/** 下载动态原图 / 原视频：鉴权请求后转本地文件 */
const downloadingIds = ref<number[]>([]);
async function onDownloadMedia(media: MomentMediaInfo): Promise<void> {
  if (!media.fileUuid || downloadingIds.value.includes(media.mediaId)) return;
  downloadingIds.value.push(media.mediaId);
  try {
    const blob = await downloadMedia(media.fileUuid);
    triggerBlobDownload(blob, media.fileName || (media.mediaType === 2 ? '动态视频' : '动态图片'));
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '下载失败，请重试');
  } finally {
    downloadingIds.value = downloadingIds.value.filter((id) => id !== media.mediaId);
  }
}

// ================= 点赞 =================
const likePending = ref(false);
async function onToggleLike(): Promise<void> {
  if (likePending.value) return;
  likePending.value = true;
  try {
    const res = await toggleMomentLike(data.value.id);
    data.value.liked = res.liked;
    data.value.likeCount = Math.max(0, (data.value.likeCount ?? 0) + (res.liked ? 1 : -1));
    emit('updated', { ...data.value });
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '操作失败');
  } finally {
    likePending.value = false;
  }
}

// ================= 评论 =================
const commentsOpen = ref(props.defaultCommentsOpen);
const comments = ref<MomentCommentInfo[]>(data.value.comments ? [...data.value.comments] : []);
const commentsLoading = ref(false);
const commentsLoaded = ref(false);
const commentText = ref('');
const commentSending = ref(false);
const replyTo = ref<{ userId: number; name: string } | null>(null);
const commentInputRef = ref<{ focus: () => void } | null>(null);
/** 评论表情面板 */
const commentEmojiVisible = ref(false);

function insertCommentEmoji(emoji: string): void {
  commentText.value += emoji;
  commentEmojiVisible.value = false;
  commentInputRef.value?.focus();
}

watch(
  () => data.value.comments,
  (list) => {
    if (!commentsLoaded.value) comments.value = list ? [...list] : [];
  },
);

async function loadAllComments(): Promise<void> {
  if (commentsLoaded.value || commentsLoading.value) return;
  commentsLoading.value = true;
  try {
    comments.value = await listMomentComments(data.value.id, undefined, 50);
    commentsLoaded.value = true;
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '评论加载失败');
  } finally {
    commentsLoading.value = false;
  }
}

async function toggleComments(): Promise<void> {
  commentsOpen.value = !commentsOpen.value;
  if (commentsOpen.value) {
    await loadAllComments();
  }
}

onMounted(() => {
  if (commentsOpen.value) void loadAllComments();
});

function startReply(c: MomentCommentInfo): void {
  replyTo.value = { userId: c.userId, name: c.nickname };
  commentsOpen.value = true;
  commentInputRef.value?.focus();
}

async function submitComment(): Promise<void> {
  const text = commentText.value.trim();
  if (!text) return;
  if (commentSending.value) return;
  commentSending.value = true;
  try {
    const created = await addMomentComment(data.value.id, text, replyTo.value?.userId);
    comments.value.push(created);
    commentsLoaded.value = true;
    data.value.commentCount = (data.value.commentCount ?? 0) + 1;
    data.value.comments = comments.value.slice(-3);
    commentText.value = '';
    replyTo.value = null;
    emit('updated', { ...data.value });
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '评论失败');
  } finally {
    commentSending.value = false;
  }
}

// ================= 可见范围（发布后修改） =================
const VISIBILITY_OPTIONS: { value: MomentVisibility; label: string; desc: string }[] = [
  { value: 1, label: '公开', desc: '所有好友可见' },
  { value: 2, label: '私密', desc: '仅自己可见' },
  { value: 3, label: '部分可见', desc: '仅选中的人可见' },
  { value: 4, label: '不给谁看', desc: '选中的好友不可见' },
];
const VISIBILITY_LABEL: Record<number, string> = {
  1: '公开', 2: '私密', 3: '部分可见', 4: '不给谁看',
};

const privacyVisible = ref(false);
const privacySaving = ref(false);
const privacyForm = ref<{ visibility: MomentVisibility; audienceIds: number[] }>({
  visibility: 1, audienceIds: [],
});

function openPrivacy(): void {
  if (!isAuthor.value) return;
  privacyForm.value = {
    visibility: (data.value.visibility ?? 1) as MomentVisibility,
    audienceIds: [...(data.value.audienceUserIds ?? [])],
  };
  privacyVisible.value = true;
}

async function savePrivacy(): Promise<void> {
  const { visibility, audienceIds } = privacyForm.value;
  if ((visibility === 3 || visibility === 4) && audienceIds.length === 0) {
    ElMessage.warning(visibility === 3 ? '请选择可见的好友' : '请选择不可见的好友');
    return;
  }
  privacySaving.value = true;
  try {
    await updateMomentVisibility(data.value.id, visibility,
      visibility === 3 || visibility === 4 ? audienceIds : undefined);
    data.value.visibility = visibility;
    data.value.audienceUserIds = visibility === 3 || visibility === 4 ? [...audienceIds] : [];
    privacyVisible.value = false;
    ElMessage.success('可见范围已更新');
    emit('updated', { ...data.value });
  } catch (e: unknown) {
    ElMessage.error((e as Error).message || '更新失败');
  } finally {
    privacySaving.value = false;
  }
}

async function onDelete(): Promise<void> {
  const ok = await showDangerConfirm('删除动态', '确定删除该条动态吗？');
  if (!ok) return;
  emit('deleted', data.value.id);
}
</script>

<template>
  <div class="moment-item" :class="{ compact }">
    <div class="moment-header">
      <UserAvatar
        :src="authorAvatar"
        :name="authorName"
        :seed="data.authorId"
        :size="compact ? 34 : 40"
        class="clickable"
        @click="emit('open-user', data)"
      />
      <div class="head-main">
        <div class="author clickable" @click="emit('open-user', data)">{{ authorName }}</div>
        <div class="time-row">
          <span class="time">{{ formatTime(data.publishTime) }}</span>
          <el-tag
            v-if="data.visibility && data.visibility !== 1"
            size="small"
            type="info"
            class="vis-tag"
            :class="{ editable: isAuthor }"
            @click="openPrivacy"
          >
            {{ VISIBILITY_LABEL[data.visibility] }}
          </el-tag>
        </div>
      </div>
      <el-button v-if="isAuthor" text size="small" class="privacy-btn" @click="openPrivacy">
        <el-icon><View /></el-icon>
      </el-button>
      <el-button v-if="isAuthor" :icon="Delete" text type="danger" size="small" @click="onDelete" />
    </div>

    <div v-if="data.text" class="moment-text">{{ data.text }}</div>

    <div v-if="data.mediaList && data.mediaList.length" class="moment-media">
      <div
        v-for="media in images"
        :key="media.mediaId"
        class="media-item"
        v-loading="mediaStates[media.mediaId]?.loading"
      >
        <el-image
          v-if="mediaStates[media.mediaId]?.url"
          :src="mediaStates[media.mediaId]?.url as string"
          :preview-src-list="imagePreviewUrls"
          :initial-index="imagePreviewUrls.indexOf(mediaStates[media.mediaId]?.url as string)"
          fit="cover"
          preview-teleported
          class="media-img"
        />
        <div v-else-if="mediaStates[media.mediaId]?.error" class="media-error">加载失败</div>
        <div v-else class="media-placeholder"><el-icon><Picture /></el-icon></div>
        <el-button
          v-if="media.fileUuid"
          class="media-download"
          :icon="Download"
          circle
          size="small"
          :loading="downloadingIds.includes(media.mediaId)"
          title="下载图片"
          @click.stop="onDownloadMedia(media)"
        />
      </div>
      <div
        v-for="media in videos"
        :key="media.mediaId"
        class="media-item video"
        v-loading="mediaStates[media.mediaId]?.loading"
      >
        <video
          v-if="mediaStates[media.mediaId]?.url"
          :src="mediaStates[media.mediaId]?.url"
          class="media-video"
          controls
          preload="metadata"
          playsinline
        />
        <div v-else-if="mediaStates[media.mediaId]?.error" class="media-error">加载失败</div>
        <div v-else class="media-placeholder"><el-icon><VideoPlay /></el-icon></div>
        <el-button
          v-if="media.fileUuid"
          class="media-download"
          :icon="Download"
          circle
          size="small"
          :loading="downloadingIds.includes(media.mediaId)"
          title="下载视频"
          @click.stop="onDownloadMedia(media)"
        />
      </div>
    </div>

    <!-- 互动栏 -->
    <div class="moment-actions">
      <el-button
        text
        size="small"
        :class="{ active: data.liked }"
        :loading="likePending"
        @click="onToggleLike"
      >
        <el-icon><Star /></el-icon>
        <span>{{ data.liked ? '已赞' : '点赞' }}</span>
        <span v-if="data.likeCount" class="cnt">{{ data.likeCount }}</span>
      </el-button>
      <el-button text size="small" @click="toggleComments">
        <el-icon><ChatDotRound /></el-icon>
        <span>评论</span>
        <span v-if="data.commentCount" class="cnt">{{ data.commentCount }}</span>
      </el-button>
      <el-button text size="small" @click="emit('share', data)">
        <el-icon><Share /></el-icon>
        <span>分享</span>
      </el-button>
      <el-button v-if="clickableDetail" text size="small" @click="emit('open-detail', data)">
        查看详情
      </el-button>
    </div>

    <!-- 评论预览 / 展开 -->
    <div v-if="!commentsOpen && comments.length" class="comment-preview" @click="toggleComments">
      <div v-for="c in comments.slice(-3)" :key="c.id" class="comment-line preview-line">
        <UserAvatar :src="c.avatar ?? undefined" :name="c.nickname" :seed="c.userId" :size="20" />
        <span class="c-name">{{ c.nickname }}：</span>
        <span class="c-text">{{ c.content }}</span>
      </div>
      <div v-if="(data.commentCount ?? 0) > 3" class="comment-more">
        查看全部 {{ data.commentCount }} 条评论
      </div>
    </div>

    <div v-if="commentsOpen" v-loading="commentsLoading" class="comment-panel">
      <div v-if="comments.length === 0" class="comment-empty">还没有评论，来抢沙发</div>
      <div v-for="c in comments" :key="c.id" class="comment-line full-line">
        <UserAvatar
          :src="c.avatar ?? undefined"
          :name="c.nickname"
          :seed="c.userId"
          :size="28"
          class="comment-avatar"
        />
        <div class="comment-body">
          <div class="comment-head">
            <span class="c-name">{{ c.nickname }}</span>
            <span v-if="c.replyToName" class="c-reply">回复 {{ c.replyToName }}</span>
            <span class="c-time">{{ formatTime(c.createTime) }}</span>
          </div>
          <div class="c-text">{{ c.content }}</div>
          <div class="c-ops">
            <span class="c-reply-btn" @click="startReply(c)">回复</span>
          </div>
        </div>
      </div>
      <div class="comment-input">
        <div v-if="replyTo" class="reply-chip">
          回复 {{ replyTo.name }}
          <el-icon class="chip-close" @click="replyTo = null"><Close /></el-icon>
        </div>
        <div class="comment-input-box">
          <el-input
            ref="commentInputRef"
            v-model="commentText"
            type="textarea"
            :rows="2"
            maxlength="500"
            :placeholder="replyTo ? `回复 ${replyTo.name}` : '写下你的评论...'"
            resize="none"
            @keydown.enter.exact.prevent="submitComment"
          />
          <EmojiPicker
            :visible="commentEmojiVisible"
            class="comment-emoji-picker"
            @select="insertCommentEmoji"
            @close="commentEmojiVisible = false"
          />
        </div>
        <div class="comment-submit">
          <button
            type="button"
            class="emoji-toggle"
            title="插入表情"
            @click="commentEmojiVisible = !commentEmojiVisible"
          >
            😊
          </button>
          <el-button size="small" :loading="commentSending" type="primary" @click="submitComment">
            发送
          </el-button>
        </div>
      </div>
    </div>

    <!-- 可见范围设置（作者） -->
    <el-dialog
      v-model="privacyVisible"
      title="谁可以看"
      width="420"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-radio-group v-model="privacyForm.visibility" class="privacy-radios">
        <el-radio v-for="opt in VISIBILITY_OPTIONS" :key="opt.value" :value="opt.value">
          {{ opt.label }}
        </el-radio>
      </el-radio-group>
      <div class="privacy-desc">
        {{ VISIBILITY_OPTIONS.find((o) => o.value === privacyForm.visibility)?.desc }}
      </div>
      <el-select
        v-if="privacyForm.visibility === 3 || privacyForm.visibility === 4"
        v-model="privacyForm.audienceIds"
        multiple
        filterable
        collapse-tags
        collapse-tags-tooltip
        size="small"
        class="audience-select"
        :placeholder="privacyForm.visibility === 3 ? '选择可见的好友' : '选择不可见的好友'"
      >
        <el-option
          v-for="f in friendStore.allFriends"
          :key="f.userId"
          :label="f.remark || f.nickname"
          :value="f.userId"
        />
      </el-select>
      <template #footer>
        <el-button @click="privacyVisible = false">取消</el-button>
        <el-button type="primary" :loading="privacySaving" @click="savePrivacy">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.moment-item {
  background: var(--bg-surface);
  border: var(--border-width) solid var(--border-color-light);
  border-radius: var(--radius-lg);
  padding: var(--space-4);
  box-shadow: var(--shadow-sm);

  &.compact {
    padding: var(--space-3);
    border-radius: var(--radius-md);
    box-shadow: none;
  }
}

.moment-header {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);

  .head-main { flex: 1; min-width: 0; }
  .author { font-weight: 500; color: var(--text-primary); font-size: 14px; }
  .time-row { display: flex; align-items: center; gap: var(--space-2); }
  .time { font-size: 12px; color: var(--text-secondary); }
  .vis-tag.editable { cursor: pointer; }
  .privacy-btn { color: var(--text-tertiary); }
}

.moment-text {
  color: var(--text-primary);
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  margin-bottom: var(--space-3);
  font-size: 14px;
}

.moment-media {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-2);

  .media-item {
    position: relative;
    aspect-ratio: 1;
    background: var(--bg-surface-sunken);
    border-radius: var(--radius-sm);
    display: flex;
    align-items: center;
    justify-content: center;
    overflow: hidden;
    color: var(--text-secondary);
    font-size: 12px;

    &.video { grid-column: span 3; aspect-ratio: 16 / 9; }

    .media-img, .media-video { width: 100%; height: 100%; object-fit: cover; }
    .media-placeholder { display: flex; align-items: center; justify-content: center; font-size: 30px; }
    .media-error { color: var(--text-tertiary); }

    .media-download {
      position: absolute;
      top: 6px;
      right: 6px;
      opacity: 0;
      transition: opacity 0.15s ease;
      background: rgba(0, 0, 0, 0.45);
      border: none;
      color: #fff;
    }

    &:hover .media-download { opacity: 1; }
  }
}

.moment-actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-3);
  padding-top: var(--space-2);
  border-top: var(--border-width) solid var(--border-color-light);

  .el-button { color: var(--text-secondary); }
  .el-button.active { color: var(--accent-primary); }
  .cnt { margin-left: 2px; font-size: 12px; }
}

.comment-preview {
  margin-top: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background: var(--bg-surface-sunken);
  border-radius: var(--radius-sm);
  cursor: pointer;

  .comment-line { font-size: 12px; line-height: 1.7; color: var(--text-secondary); }
  .preview-line { display: flex; align-items: center; gap: 6px; }
  .preview-line .c-text { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .c-name { color: var(--accent-primary); flex-shrink: 0; }
  .comment-more { font-size: 12px; color: var(--accent-primary); margin-top: 2px; }
}

.comment-panel {
  margin-top: var(--space-2);
  padding: var(--space-3);
  background: var(--bg-surface-sunken);
  border-radius: var(--radius-sm);

  .comment-empty { font-size: 12px; color: var(--text-tertiary); padding: var(--space-2) 0; }
  .comment-line { padding: var(--space-2) 0; border-bottom: var(--border-width) dashed var(--border-color-light); }
  .full-line { display: flex; align-items: flex-start; gap: var(--space-2); }
  .comment-avatar { flex-shrink: 0; margin-top: 2px; }
  .comment-body { flex: 1; min-width: 0; }
  .comment-head { display: flex; align-items: center; gap: var(--space-2); }
  .c-name { font-size: 12px; color: var(--accent-primary); }
  .c-reply { font-size: 11px; color: var(--text-tertiary); }
  .c-time { margin-left: auto; font-size: 11px; color: var(--text-tertiary); }
  .c-text { font-size: 13px; color: var(--text-primary); margin-top: 2px; word-break: break-word; }
  .c-ops { text-align: right; }
  .c-reply-btn { font-size: 11px; color: var(--text-tertiary); cursor: pointer; }
}

.comment-input {
  margin-top: var(--space-3);

  .reply-chip {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    font-size: 12px;
    color: var(--text-secondary);
    background: var(--bg-surface);
    border-radius: var(--radius-sm);
    padding: 2px 8px;
    margin-bottom: var(--space-2);
  }
  .chip-close { cursor: pointer; }
  .comment-input-box { position: relative; }
  .comment-emoji-picker {
    position: absolute;
    right: 0;
    bottom: calc(100% + 8px);
    z-index: 20;
  }
  .comment-submit {
    margin-top: var(--space-2);
    display: flex;
    align-items: center;
    justify-content: space-between;
  }
  .emoji-toggle {
    border: none;
    background: transparent;
    font-size: 18px;
    line-height: 1;
    cursor: pointer;
    padding: 2px 4px;
    border-radius: 6px;

    &:hover { background: var(--bg-surface); }
  }
}

.privacy-radios { display: flex; flex-wrap: wrap; gap: var(--space-2); }
.privacy-desc { font-size: 12px; color: var(--text-tertiary); margin-top: var(--space-2); }
.audience-select { width: 100%; margin-top: var(--space-3); }

.clickable { cursor: pointer; }
</style>
