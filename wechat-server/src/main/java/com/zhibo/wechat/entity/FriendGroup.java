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
 * 好友分组
 */
@Data
@TableName("friend_group")
public class FriendGroup implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int TYPE_DEFAULT = 0;
    public static final int TYPE_CUSTOM = 1;
    public static final String DEFAULT_NAME = "我的好友";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String name;

    /** 0默认分组 1自定义分组 */
    private Integer groupType;

    private Integer sort;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}