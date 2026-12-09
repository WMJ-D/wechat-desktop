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
 * 群聊
 */
@Data
@TableName("chat_group")
public class ChatGroup implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_NORMAL = 1;
    public static final int STATUS_DISSOLVED = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private Long ownerId;

    private String avatar;

    /** 群公告（群主/管理员可编辑，≤500 字） */
    private String notice;

    /** 允许群内非好友成员直接聊天：0关闭 1开启 */
    private Integer allowNonFriendChat;

    /** 1正常 2已解散 */
    private Integer groupStatus;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}