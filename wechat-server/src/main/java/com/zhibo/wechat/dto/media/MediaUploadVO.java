package com.zhibo.wechat.dto.media;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 媒体上传结果
 */
@Data
@Builder
public class MediaUploadVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 对外暴露的存储UUID（发送消息时作为 mediaInfo.fileId） */
    private String fileId;

    /** media_asset 主键（动态发布等场景需要数字主键时使用） */
    private Long mediaId;

    /** 云端文件ID，仅 bizType=2 时有值 */
    private Long cloudFileId;

    private String fileName;

    private Long fileSize;

    /** 1聊天媒体 2云文件 3动态媒体 */
    private Integer bizType;
}
