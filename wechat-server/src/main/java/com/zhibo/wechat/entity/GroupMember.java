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
 * 群成员
 */
@Data
@TableName("group_member")
public class GroupMember implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final int ROLE_OWNER = 0;
    public static final int ROLE_MEMBER = 1;
    /** 管理员：由群主设置，可管理群公告、成员、非好友直聊开关 */
    public static final int ROLE_ADMIN = 2;

    public static final int STATUS_IN = 1;
    public static final int STATUS_QUIT = 2;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long userId;

    /** 0群主 1普通成员 2管理员 */
    private Integer memberRole;

    /** 我在本群的昵称（仅群内展示，空则用全局昵称） */
    private String groupNickname;

    /** 1在群 2已退群 */
    private Integer memberStatus;

    /** 入群时间（控制历史可见） */
    private LocalDateTime joinTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}