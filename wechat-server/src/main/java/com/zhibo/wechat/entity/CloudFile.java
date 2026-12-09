package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 云端文件
 */
@Data
@TableName("cloud_file")
public class CloudFile implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_UPLOADING = 0;
    public static final int STATUS_AVAILABLE = 1;
    public static final int STATUS_FAILED = 2;

    public static final int SOURCE_UPLOAD = 1;
    public static final int SOURCE_CHAT = 2;
    /** 来源：动态附件（发布动态时自动入库） */
    public static final int SOURCE_MOMENT = 3;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ownerId;

    private String fileName;

    private Long fileSize;

    private String fileMd5;

    private String storagePath;

    /** 0上传中 1可用 2失败 */
    private Integer fileStatus;

    /** 1本地上传 2聊天转存 */
    private Integer sourceType;

    private Long sourceMsgId;

    private LocalDateTime uploadTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}