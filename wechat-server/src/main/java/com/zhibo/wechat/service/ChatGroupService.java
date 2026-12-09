package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.group.GroupMemberVO;
import com.zhibo.wechat.dto.group.GroupSettingsVO;
import com.zhibo.wechat.dto.group.GroupSummaryVO;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.GroupMember;

import java.util.List;

/**
 * 群聊服务
 */
public interface ChatGroupService {

    /** 创建群聊：至少 2 名好友 */
    Long createGroup(String name, List<Long> memberIds);

    /** 群详情 */
    ChatGroup detail(Long groupId);

    /** 成员列表 */
    List<GroupMember> members(Long groupId);

    /** 邀请成员（仅群主） */
    void invite(Long groupId, List<Long> userIds);

    /** 退群（群主禁止） */
    void exit(Long groupId);

    /** 解散群（仅群主） */
    void dismiss(Long groupId);

    /** 是否在群 */
    boolean isMember(Long userId, Long groupId);

    /**
     * 在群成员列表（member_status=在群）。
     * 不依赖当前登录用户上下文，供群消息广播使用。
     */
    List<GroupMember> activeMembers(Long groupId);

    /**
     * 成员记录（含已退群），用于入群时间隔离等校验；无记录返回 null。
     * 不依赖当前登录用户上下文。
     */
    GroupMember memberOf(Long groupId, Long userId);

    /**
     * 群消息发送校验：发送者须为在群成员且群未解散，否则抛 BizException。
     * 不依赖当前登录用户上下文，供 WebSocket 消息处理使用。
     */
    void checkSendable(Long groupId, Long userId);

    /** 我加入的群列表（在群，按群创建时间倒序） */
    List<GroupSummaryVO> myGroups();

    /** 群设置详情（含成员列表、我的角色与群昵称） */
    GroupSettingsVO settings(Long groupId);

    /**
     * 更新群设置：群名称 / 群公告 / 非好友直聊开关 / 我在本群的昵称。
     * 群名称、群公告、直聊开关仅群主与管理员可改；群昵称任何在群成员可改自己的。
     * 传 null 表示该字段不修改。
     */
    void updateSettings(Long groupId, String name, String notice,
                        Integer allowNonFriendChat, String myGroupNickname);

    /** 设置 / 取消管理员（仅群主） */
    void setAdmin(Long groupId, Long userId, boolean admin);

    /** 移除群成员（群主/管理员；群主不可被移除） */
    void removeMember(Long groupId, Long userId);

    /**
     * 添加成员（群主/管理员），允许添加非好友用户。
     * 与 invite 的区别：不要求对方是自己的好友。
     */
    void addMembers(Long groupId, List<Long> userIds);

    /**
     * 群内非好友成员能否直接发起私聊。
     * 同群且群已开启 allow_non_friend_chat 时返回 true。
     */
    boolean canChatWithinGroup(Long userId, Long peerUserId, Long groupId);

    /**
     * 两人是否存在于同一个「已开启非好友直聊」的群。
     * 用于私聊消息与历史记录的放行判断，使群内非好友成员可直接私聊。
     */
    boolean hasCommonGroupWithChatPermission(Long userA, Long userB);
}