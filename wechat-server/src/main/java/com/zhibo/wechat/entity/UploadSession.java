package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 分片上传会话
 * <p>分片合并阶段需要 owner/文件名/大小/MD5 才能写入 media_asset，故落库保存。</p>
 */
@Data
@TableName("upload_session")
public class UploadSession implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_UPLOADING = 0;
    public static final int STATUS_COMPLETED = 1;
    public static final int STATUS_FAILED = 2;
    public static final int STATUS_EXPIRED = 3;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上传会话UUID */
    private String uploadId;

    private Long ownerId;

    /** 1聊天媒体 2云文件 3动态媒体 */
    private Integer bizType;

    private String fileName;

    private Long fileSize;

    private String fileMd5;

    private Integer chunkSize;

    private Integer totalChunks;

    /** 已收分片位图（逗号分隔） */
    private String receivedChunks;

    /** 合并后文件路径 */
    private String storagePath;

    /** 0上传中 1完成 2失败 3过期 */
    private Integer sessionStatus;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
