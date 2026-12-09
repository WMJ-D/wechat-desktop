package com.zhibo.wechat.dto.group;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 群设置视图（对应微信「群聊信息」面板）
 */
@Data
@Builder
public class GroupSettingsVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long groupId;

    /** 群聊名称 */
    private String name;

    private Long ownerId;

    private String avatar;

    /** 群公告（群主未设置时为 null） */
    private String notice;

    /** 允许群内非好友成员直接聊天：0关闭 1开启 */
    private Integer allowNonFriendChat;

    /** 1正常 2已解散 */
    private Integer groupStatus;

    /** 群成员数（在群） */
    private Integer memberCount;

    /** 我的角色：0群主 1普通成员 2管理员 */
    private Integer myRole;

    /** 我在本群的昵称 */
    private String myGroupNickname;

    /** 群成员列表（仅群主/管理员可见完整列表时返回；普通成员同样可查看） */
    private List<GroupMemberVO> members;
}
