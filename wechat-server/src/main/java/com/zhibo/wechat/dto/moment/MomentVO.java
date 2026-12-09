package com.zhibo.wechat.dto.moment;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 好友动态视图
 * <p>字段与前端 {@code api/moment.ts} 的 MomentInfo / MomentMediaInfo 对齐。</p>
 */
@Data
@Builder
public class MomentVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 动态ID */
    private Long id;

    /** 作者ID */
    private Long authorId;

    /** 作者昵称 */
    private String authorNickname;

    /** 作者头像 */
    private String authorAvatar;

    /** 正文 */
    private String text;

    /** 1公开 2私密 3部分可见 4不给谁看 */
    private Integer visibility;

    /** 可见范围名单（visibility=3/4 时返回本人视角下的用户ID） */
    private List<Long> audienceUserIds;

    /** 1正常 2已删除 */
    private Integer momentStatus;

    /** 发布时间（毫秒时间戳，前端按 number 消费） */
    private Long publishTime;

    /** 媒体列表（图片在前、视频在后） */
    private List<MediaInfo> mediaList;

    /** 当前用户是否已点赞 */
    private Boolean liked;

    /** 点赞数 */
    private Long likeCount;

    /** 评论数 */
    private Long commentCount;

    /** 分享到聊天的次数 */
    private Long shareCount;

    /** 最新评论（最多 3 条，用于卡片预览） */
    private List<CommentInfo> comments;

    /**
     * 动态评论项
     */
    @Data
    @Builder
    public static class CommentInfo implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        private Long id;

        private Long userId;

        /** 评论人昵称（已按好友备注优先取值） */
        private String nickname;

        private String avatar;

        private String content;

        /** 回复的评论人ID */
        private Long replyToUserId;

        /** 回复的评论人昵称 */
        private String replyToName;

        /** 评论时间（毫秒时间戳） */
        private Long createTime;
    }

    /**
     * 动态媒体项
     */
    @Data
    @Builder
    public static class MediaInfo implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        /** media_asset 主键 */
        private Long mediaId;

        /** 1图片 2视频 */
        private Integer mediaType;

        /** media_asset.file_uuid，前端据此拼接鉴权下载地址 */
        private String fileUuid;

        /** 与 fileUuid 同值，兼容前端 mediaInfo.fileId 命名 */
        private String fileId;

        /** 原始文件名 */
        private String fileName;

        /** MIME 类型 */
        private String mimeType;

        /** 相对下载路径（需携带 Authorization 头） */
        private String url;
    }
}
