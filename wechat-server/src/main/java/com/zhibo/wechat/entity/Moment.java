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
 * 好友动态
 */
@Data
@TableName("moment")
public class Moment implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int STATUS_NORMAL = 1;
    public static final int STATUS_DELETED = 2;

    /** 可见范围：公开（全部好友） */
    public static final int VISIBLE_PUBLIC = 1;
    /** 可见范围：私密（仅自己） */
    public static final int VISIBLE_PRIVATE = 2;
    /** 可见范围：部分可见（白名单） */
    public static final int VISIBLE_INCLUDE = 3;
    /** 可见范围：不给谁看（黑名单） */
    public static final int VISIBLE_EXCLUDE = 4;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long authorId;

    /** 正文（≤1000字） */
    private String text;

    /** 1公开 2私密 3部分可见 4不给谁看 */
    private Integer visibility;

    /** 1正常 2已删除 */
    private Integer momentStatus;

    private LocalDateTime publishTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}