package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 离线消息
 */
@Data
@TableName("offline_message")
public class OfflineMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long messageId;

    private Long receiverId;

    /** 过期时间（30天后） */
    private LocalDateTime expireTime;

    private LocalDateTime createTime;
}