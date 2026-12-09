package com.zhibo.wechat.dto.media;

import com.zhibo.wechat.entity.CloudFile;
import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 云端文件列表项
 */
@Data
@Builder
public class CloudFileVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private Long ownerId;

    private String fileName;

    private Long fileSize;

    private String fileMd5;

    /** 上传时间（毫秒时间戳） */
    private Long uploadTime;

    /** 1本地上传 2聊天转存 */
    private Integer sourceType;

    /**
     * 实体转视图
     */
    public static CloudFileVO from(CloudFile cf) {
        if (cf == null) {
            return null;
        }
        return CloudFileVO.builder()
                .id(cf.getId())
                .ownerId(cf.getOwnerId())
                .fileName(cf.getFileName())
                .fileSize(cf.getFileSize())
                .fileMd5(cf.getFileMd5())
                .uploadTime(cf.getUploadTime() == null ? null
                        : cf.getUploadTime().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                .sourceType(cf.getSourceType())
                .build();
    }
}
