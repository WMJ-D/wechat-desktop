package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 媒体资源
 */
@Data
@TableName("media_asset")
public class MediaAsset implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_UPLOADING = 0;
    public static final int STATUS_AVAILABLE = 1;
    public static final int STATUS_FAILED = 2;

    /** 业务类型：1聊天媒体 2云文件 3动态媒体（与 upload_session.biz_type 语义一致） */
    public static final int BIZ_CHAT = 1;
    public static final int BIZ_CLOUD = 2;
    public static final int BIZ_MOMENT = 3;
    /** 业务类型：4头像（仅头像允许匿名读取，其余媒体仍走鉴权下载） */
    public static final int BIZ_AVATAR = 4;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 存储UUID（对外暴露） */
    private String fileUuid;

    private Long ownerId;

    private String fileName;

    private Long fileSize;

    private String fileMd5;

    private String mimeType;

    private String storagePath;

    /** 语音/视频时长（秒） */
    private Integer duration;

    private Integer width;
    private Integer height;

    /** 0上传中 1可用 2失败 */
    private Integer assetStatus;

    /**
     * 业务类型（1聊天 2云盘 3动态）。
     * media_asset 表无该列，业务类型由 storage_path 中的 biz_ 目录承载，这里仅做内存态承载。
     */
    @TableField(exist = false)
    private Integer bizType;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}