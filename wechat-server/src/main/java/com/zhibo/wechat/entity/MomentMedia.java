package com.zhibo.wechat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 动态媒体关联
 */
@Data
@TableName("moment_media")
public class MomentMedia implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int TYPE_IMAGE = 1;
    public static final int TYPE_VIDEO = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long momentId;

    private Long mediaId;

    /** 1图片 2视频 */
    private Integer mediaType;

    private Integer sort;

    private LocalDateTime createTime;
}