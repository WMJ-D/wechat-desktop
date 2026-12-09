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
 * 动态评论
 */
@Data
@TableName("moment_comment")
public class MomentComment implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_NORMAL = 1;
    public static final int STATUS_DELETED = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long momentId;

    private Long userId;

    /** 评论内容（≤500 字） */
    private String content;

    /** 回复的评论人（可空） */
    private Long replyToUserId;

    private Integer status;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
