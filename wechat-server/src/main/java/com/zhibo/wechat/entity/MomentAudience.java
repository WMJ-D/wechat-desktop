package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 动态可见范围名单（白名单 / 黑名单）
 */
@Data
@TableName("moment_audience")
public class MomentAudience implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long momentId;

    private Long userId;

    /** 3部分可见 4不给谁看（与 moment.visibility 对应） */
    private Integer audienceType;

    private LocalDateTime createTime;
}
