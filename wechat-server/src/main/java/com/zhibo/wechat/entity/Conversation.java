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
 * 会话
 */
@Data
@TableName("conversation")
public class Conversation implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int TYPE_PRIVATE = 1;
    public static final int TYPE_GROUP = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 1单聊 2群聊 */
    private Integer conversationType;

    /** 单聊为好友ID，群聊为群ID */
    private Long targetId;

    /** 会话归属用户 */
    private Long ownerId;

    private Long lastMsgId;
    private LocalDateTime lastMsgTime;

    /** 最后已读消息ID（已读水位线；未读数按 id > 该值 实时计算） */
    private Long lastReadMsgId;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}