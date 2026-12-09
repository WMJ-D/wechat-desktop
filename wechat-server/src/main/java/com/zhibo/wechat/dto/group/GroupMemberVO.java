package com.zhibo.wechat.dto.group;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 群成员视图（含用户资料，供群设置面板与 @ 选择器使用）
 */
@Data
@Builder
public class GroupMemberVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;

    private String nickname;

    private String avatar;

    /** 好友备注（非好友时为 null） */
    private String remark;

    /** 我在本群的昵称 */
    private String groupNickname;

    /** 0群主 1普通成员 2管理员 */
    private Integer memberRole;

    /** 1在群 2已退群 */
    private Integer memberStatus;

    /** 是否我的好友（用于「非好友成员直接聊天」判断） */
    private Boolean friend;

    /** 入群时间（毫秒时间戳） */
    private Long joinTime;
}
