package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.group.GroupMemberVO;
import com.zhibo.wechat.dto.group.GroupSettingsVO;
import com.zhibo.wechat.dto.group.GroupSummaryVO;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.Conversation;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.ChatGroupMapper;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.mapper.GroupMemberMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.ChatGroupService;
import com.zhibo.wechat.service.ConversationService;
import com.zhibo.wechat.service.FriendService;
import com.zhibo.wechat.websocket.WebSocketSessionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 群聊服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatGroupServiceImpl implements ChatGroupService {

    private final ChatGroupMapper chatGroupMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final FriendMapper friendMapper;
    private final UserMapper userMapper;
    private final FriendService friendService;
    private final ConversationService conversationService;
    private final WebSocketSessionManager sessionManager;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createGroup(String name, List<Long> memberIds) {
        Long ownerId = UserContext.requireUserId();
        if (!StringUtils.hasText(name) || name.length() > 30) {
            throw new BizException(ErrorCode.GROUP_NAME_INVALID);
        }
        if (memberIds == null || memberIds.size() < 2) {
            throw new BizException(ErrorCode.GROUP_MEMBER_NOT_ENOUGH);
        }
        // 校验所有成员均为好友
        List<Long> invalidIds = new ArrayList<>();
        for (Long mid : memberIds) {
            if (!friendService.isFriend(ownerId, mid)) {
                invalidIds.add(mid);
            }
        }
        if (!invalidIds.isEmpty()) {
            throw new BizException(ErrorCode.GROUP_MEMBER_INVALID,
                    "以下用户已不是您的好友: " + invalidIds);
        }

        ChatGroup group = new ChatGroup();
        group.setName(name);
        group.setOwnerId(ownerId);
        group.setGroupStatus(ChatGroup.STATUS_NORMAL);
        group.setAllowNonFriendChat(0);
        chatGroupMapper.insert(group);

        // 插入群主
        insertMember(group.getId(), ownerId, GroupMember.ROLE_OWNER);
        // 插入成员
        for (Long mid : memberIds) {
            insertMember(group.getId(), mid, GroupMember.ROLE_MEMBER);
        }
        // 会话行按 owner 维度存储：群主与每个成员各建一行，
        // 保证每个成员的会话列表里都能看到该群（spec 5.4.1.3）
        conversationService.ensureConversation(ownerId, Conversation.TYPE_GROUP, group.getId());
        for (Long mid : memberIds) {
            conversationService.ensureConversation(mid, Conversation.TYPE_GROUP, group.getId());
        }
        // 通知所有成员
        notifyMembers(group.getId(), "GROUP_UPDATED", Map.of("groupId", group.getId(), "name", name));
        return group.getId();
    }

    private void insertMember(Long groupId, Long userId, int role) {
        GroupMember m = new GroupMember();
        m.setGroupId(groupId);
        m.setUserId(userId);
        m.setMemberRole(role);
        m.setMemberStatus(GroupMember.STATUS_IN);
        m.setJoinTime(LocalDateTime.now());
        groupMemberMapper.insert(m);
    }

    @Override
    public ChatGroup detail(Long groupId) {
        Long uid = UserContext.requireUserId();
        if (!isMember(uid, groupId)) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
        }
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        return group;
    }

    @Override
    public List<GroupMember> members(Long groupId) {
        Long uid = UserContext.requireUserId();
        if (!isMember(uid, groupId)) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
        }
        List<GroupMember> list = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)
                .orderByAsc(GroupMember::getJoinTime));
        // 群主 → 管理员 → 普通成员，同级按入群时间
        list.sort((a, b) -> {
            int ra = roleWeight(a.getMemberRole());
            int rb = roleWeight(b.getMemberRole());
            if (ra != rb) return Integer.compare(ra, rb);
            return a.getJoinTime().compareTo(b.getJoinTime());
        });
        return list;
    }

    /** 角色展示权重：群主最前，管理员其次，普通成员最后 */
    private int roleWeight(Integer role) {
        if (Objects.equals(role, GroupMember.ROLE_OWNER)) return 0;
        if (Objects.equals(role, GroupMember.ROLE_ADMIN)) return 1;
        return 2;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void invite(Long groupId, List<Long> userIds) {
        Long uid = UserContext.requireUserId();
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null || !Objects.equals(ChatGroup.STATUS_NORMAL, group.getGroupStatus())) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (!Objects.equals(group.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.GROUP_OWNER_ONLY);
        }
        for (Long targetUid : userIds) {
            if (!friendService.isFriend(uid, targetUid)) {
                throw new BizException(ErrorCode.GROUP_MEMBER_INVALID);
            }
            GroupMember existing = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getGroupId, groupId)
                    .eq(GroupMember::getUserId, targetUid).last("LIMIT 1"));
            if (existing != null) {
                if (Objects.equals(GroupMember.STATUS_QUIT, existing.getMemberStatus())) {
                    existing.setMemberStatus(GroupMember.STATUS_IN);
                    existing.setJoinTime(LocalDateTime.now());
                    groupMemberMapper.updateById(existing);
                }
            } else {
                insertMember(groupId, targetUid, GroupMember.ROLE_MEMBER);
            }
            // 新入群成员补建会话行
            conversationService.ensureConversation(targetUid, Conversation.TYPE_GROUP, groupId);
        }
        notifyMembers(groupId, "GROUP_UPDATED", Map.of("groupId", groupId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void exit(Long groupId) {
        Long uid = UserContext.requireUserId();
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (Objects.equals(group.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.GROUP_OWNER_ONLY, "群主不能退群，可选择解散");
        }
        GroupMember m = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getUserId, uid).last("LIMIT 1"));
        if (m == null || Objects.equals(GroupMember.STATUS_QUIT, m.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
        }
        m.setMemberStatus(GroupMember.STATUS_QUIT);
        groupMemberMapper.updateById(m);
        notifyMembers(groupId, "GROUP_UPDATED", Map.of("groupId", groupId, "exitUserId", uid));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void dismiss(Long groupId) {
        Long uid = UserContext.requireUserId();
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (!Objects.equals(group.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.GROUP_OWNER_ONLY);
        }
        group.setGroupStatus(ChatGroup.STATUS_DISSOLVED);
        chatGroupMapper.updateById(group);
        // 更新所有成员状态：群主保留成员身份，解散后仍可查看群（spec 5.4.1.7 / A-7）
        GroupMember update = new GroupMember();
        update.setMemberStatus(GroupMember.STATUS_QUIT);
        groupMemberMapper.update(update, new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .ne(GroupMember::getUserId, uid));
        notifyMembers(groupId, "GROUP_UPDATED", Map.of("groupId", groupId, "dissolved", true));
    }

    @Override
    public boolean isMember(Long userId, Long groupId) {
        GroupMember m = memberOf(groupId, userId);
        return m != null && Objects.equals(GroupMember.STATUS_IN, m.getMemberStatus());
    }

    @Override
    public List<GroupMember> activeMembers(Long groupId) {
        return groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN));
    }

    @Override
    public GroupMember memberOf(Long groupId, Long userId) {
        return groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getUserId, userId).last("LIMIT 1"));
    }

    @Override
    public void checkSendable(Long groupId, Long userId) {
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (!Objects.equals(ChatGroup.STATUS_NORMAL, group.getGroupStatus())) {
            throw new BizException(ErrorCode.GROUP_DISSOLVED);
        }
        GroupMember m = memberOf(groupId, userId);
        if (m == null || !Objects.equals(GroupMember.STATUS_IN, m.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED, "您已退出该群");
        }
    }

    @Override
    public List<GroupSummaryVO> myGroups() {
        Long uid = UserContext.requireUserId();
        List<GroupMember> myMembers = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getUserId, uid)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN));
        if (myMembers.isEmpty()) {
            return List.of();
        }
        List<Long> groupIds = myMembers.stream().map(GroupMember::getGroupId).distinct().toList();
        Map<Long, LocalDateTime> joinTimeMap = new HashMap<>();
        for (GroupMember m : myMembers) {
            joinTimeMap.putIfAbsent(m.getGroupId(), m.getJoinTime());
        }
        List<ChatGroup> groups = chatGroupMapper.selectList(new LambdaQueryWrapper<ChatGroup>()
                .in(ChatGroup::getId, groupIds)
                .orderByDesc(ChatGroup::getCreateTime));
        // 各群在群成员数（含群主）
        Map<Long, Long> countMap = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .in(GroupMember::getGroupId, groupIds)
                        .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)).stream()
                .collect(Collectors.groupingBy(GroupMember::getGroupId, Collectors.counting()));
        List<GroupSummaryVO> result = new ArrayList<>();
        for (ChatGroup g : groups) {
            result.add(GroupSummaryVO.builder()
                    .id(g.getId())
                    .name(g.getName())
                    .ownerId(g.getOwnerId())
                    .avatar(g.getAvatar())
                    .groupStatus(g.getGroupStatus())
                    .memberCount(countMap.getOrDefault(g.getId(), 0L).intValue())
                    .joinTime(joinTimeMap.get(g.getId()))
                    .build());
        }
        return result;
    }

    // ============================================================
    //  群设置：公告 / 管理员 / 群昵称 / 非好友成员
    // ============================================================

    @Override
    public GroupSettingsVO settings(Long groupId) {
        Long uid = UserContext.requireUserId();
        GroupMember me = memberOf(groupId, uid);
        if (me == null || !Objects.equals(GroupMember.STATUS_IN, me.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
        }
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        List<GroupMember> memberRows = members(groupId);
        List<GroupMemberVO> memberVos = toMemberVos(uid, memberRows);
        return GroupSettingsVO.builder()
                .groupId(groupId)
                .name(group.getName())
                .ownerId(group.getOwnerId())
                .avatar(group.getAvatar())
                .notice(group.getNotice())
                .allowNonFriendChat(group.getAllowNonFriendChat() == null ? 0 : group.getAllowNonFriendChat())
                .groupStatus(group.getGroupStatus())
                .memberCount(memberVos.size())
                .myRole(me.getMemberRole())
                .myGroupNickname(me.getGroupNickname())
                .members(memberVos)
                .build();
    }

    /** 组装成员视图：补充用户资料、好友备注与好友关系 */
    private List<GroupMemberVO> toMemberVos(Long viewerId, List<GroupMember> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = rows.stream().map(GroupMember::getUserId).distinct().toList();
        Map<Long, User> userMap = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        // 当前用户的全部好友关系（用于「备注」与「是否好友」）
        Map<Long, String> friendRemarkMap = new HashMap<>();
        java.util.Set<Long> friendIdSet = new java.util.HashSet<>();
        for (Friend f : friendMapper.selectList(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, viewerId))) {
            friendIdSet.add(f.getFriendId());
            if (f.getRemark() != null && !f.getRemark().isEmpty()) {
                friendRemarkMap.put(f.getFriendId(), f.getRemark());
            }
        }
        List<GroupMemberVO> result = new ArrayList<>(rows.size());
        for (GroupMember m : rows) {
            User u = userMap.get(m.getUserId());
            result.add(GroupMemberVO.builder()
                    .userId(m.getUserId())
                    .nickname(u == null ? "" : u.getNickname())
                    .avatar(u == null ? null : u.getAvatar())
                    .remark(friendRemarkMap.get(m.getUserId()))
                    .groupNickname(m.getGroupNickname())
                    .memberRole(m.getMemberRole())
                    .memberStatus(m.getMemberStatus())
                    .friend(friendIdSet.contains(m.getUserId()))
                    .joinTime(m.getJoinTime() == null ? null
                            : m.getJoinTime().atZone(java.time.ZoneId.systemDefault())
                            .toInstant().toEpochMilli())
                    .build());
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSettings(Long groupId, String name, String notice,
                               Integer allowNonFriendChat, String myGroupNickname) {
        Long uid = UserContext.requireUserId();
        GroupMember me = requireInGroup(groupId, uid);
        boolean manager = isManager(me.getMemberRole());

        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        boolean changed = false;

        if (name != null) {
            if (!manager) {
                throw new BizException(ErrorCode.GROUP_ADMIN_ONLY, "仅群主或管理员可修改群名称");
            }
            String value = name.trim();
            if (value.isEmpty() || value.length() > 30) {
                throw new BizException(ErrorCode.GROUP_NAME_INVALID);
            }
            group.setName(value);
            changed = true;
        }
        if (notice != null) {
            if (!manager) {
                throw new BizException(ErrorCode.GROUP_ADMIN_ONLY, "仅群主或管理员可修改群公告");
            }
            String value = notice.trim();
            if (value.length() > 500) {
                throw new BizException(ErrorCode.PARAM_ERROR, "群公告不能超过 500 字");
            }
            group.setNotice(value.isEmpty() ? null : value);
            changed = true;
        }
        if (allowNonFriendChat != null) {
            if (!manager) {
                throw new BizException(ErrorCode.GROUP_ADMIN_ONLY,
                        "仅群主或管理员可设置非好友成员直接聊天");
            }
            group.setAllowNonFriendChat(allowNonFriendChat == 0 ? 0 : 1);
            changed = true;
        }
        if (changed) {
            chatGroupMapper.updateById(group);
        }

        if (myGroupNickname != null) {
            String value = myGroupNickname.trim();
            if (value.length() > 32) {
                throw new BizException(ErrorCode.PARAM_ERROR, "群昵称不能超过 32 个字符");
            }
            me.setGroupNickname(value.isEmpty() ? null : value);
            groupMemberMapper.updateById(me);
        }

        if (changed) {
            notifyMembers(groupId, "GROUP_UPDATED", Map.of(
                    "groupId", groupId,
                    "name", group.getName(),
                    "notice", group.getNotice() == null ? "" : group.getNotice(),
                    "allowNonFriendChat", group.getAllowNonFriendChat() == null ? 0 : group.getAllowNonFriendChat()));
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setAdmin(Long groupId, Long userId, boolean admin) {
        Long uid = UserContext.requireUserId();
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (!Objects.equals(group.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.GROUP_OWNER_ONLY);
        }
        if (Objects.equals(userId, group.getOwnerId())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "群主不能调整自己的角色");
        }
        GroupMember target = memberOf(groupId, userId);
        if (target == null || !Objects.equals(GroupMember.STATUS_IN, target.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_MEMBER_NOT_FOUND, "该用户不在群内");
        }
        target.setMemberRole(admin ? GroupMember.ROLE_ADMIN : GroupMember.ROLE_MEMBER);
        groupMemberMapper.updateById(target);
        notifyMembers(groupId, "GROUP_UPDATED", Map.of(
                "groupId", groupId, "adminUserId", userId, "admin", admin));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long groupId, Long userId) {
        Long uid = UserContext.requireUserId();
        GroupMember me = requireInGroup(groupId, uid);
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        if (Objects.equals(userId, group.getOwnerId())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "不能移除群主");
        }
        if (Objects.equals(userId, uid)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请使用退出群聊");
        }
        GroupMember target = memberOf(groupId, userId);
        if (target == null || !Objects.equals(GroupMember.STATUS_IN, target.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_MEMBER_NOT_FOUND, "该用户不在群内");
        }
        boolean manager = isManager(me.getMemberRole());
        if (!manager) {
            throw new BizException(ErrorCode.GROUP_ADMIN_ONLY, "仅群主或管理员可移除成员");
        }
        // 管理员之间不能互相移除，只有群主可以
        if (Objects.equals(target.getMemberRole(), GroupMember.ROLE_ADMIN)
                && !Objects.equals(me.getMemberRole(), GroupMember.ROLE_OWNER)) {
            throw new BizException(ErrorCode.GROUP_ADMIN_ONLY, "只有群主可以移除管理员");
        }
        target.setMemberStatus(GroupMember.STATUS_QUIT);
        groupMemberMapper.updateById(target);
        notifyMembers(groupId, "GROUP_UPDATED", Map.of(
                "groupId", groupId, "removedUserId", userId));
        // 通知被移除者刷新群列表
        sessionManager.sendToUser(userId, buildGroupNotify(Map.of(
                "groupId", groupId, "removed", true)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addMembers(Long groupId, List<Long> userIds) {
        Long uid = UserContext.requireUserId();
        GroupMember me = requireInGroup(groupId, uid);
        if (!isManager(me.getMemberRole())) {
            throw new BizException(ErrorCode.GROUP_ADMIN_ONLY, "仅群主或管理员可添加成员");
        }
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null || !Objects.equals(ChatGroup.STATUS_NORMAL, group.getGroupStatus())) {
            throw new BizException(ErrorCode.GROUP_DISSOLVED);
        }
        if (userIds == null || userIds.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择要添加的成员");
        }
        for (Long targetUid : userIds) {
            if (Objects.equals(targetUid, uid)) {
                continue;
            }
            User user = userMapper.selectById(targetUid);
            if (user == null || !Objects.equals(user.getStatus(), 1)) {
                throw new BizException(ErrorCode.USER_NOT_FOUND);
            }
            GroupMember existing = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getGroupId, groupId)
                    .eq(GroupMember::getUserId, targetUid).last("LIMIT 1"));
            if (existing != null) {
                if (Objects.equals(GroupMember.STATUS_QUIT, existing.getMemberStatus())) {
                    existing.setMemberStatus(GroupMember.STATUS_IN);
                    existing.setMemberRole(GroupMember.ROLE_MEMBER);
                    existing.setJoinTime(LocalDateTime.now());
                    groupMemberMapper.updateById(existing);
                }
            } else {
                insertMember(groupId, targetUid, GroupMember.ROLE_MEMBER);
            }
            conversationService.ensureConversation(targetUid, Conversation.TYPE_GROUP, groupId);
        }
        notifyMembers(groupId, "GROUP_UPDATED", Map.of("groupId", groupId));
    }

    @Override
    public boolean canChatWithinGroup(Long userId, Long peerUserId, Long groupId) {
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null || !Objects.equals(ChatGroup.STATUS_NORMAL, group.getGroupStatus())) {
            return false;
        }
        if (!Objects.equals(group.getAllowNonFriendChat(), 1)) {
            return false;
        }
        return isMember(userId, groupId) && isMember(peerUserId, groupId);
    }

    @Override
    public boolean hasCommonGroupWithChatPermission(Long userA, Long userB) {
        if (Objects.equals(userA, userB)) {
            return false;
        }
        List<Long> groupIdsA = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .eq(GroupMember::getUserId, userA)
                        .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)).stream()
                .map(GroupMember::getGroupId).toList();
        if (groupIdsA.isEmpty()) {
            return false;
        }
        List<Long> groupIdsB = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .eq(GroupMember::getUserId, userB)
                        .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)).stream()
                .map(GroupMember::getGroupId).toList();
        if (groupIdsB.isEmpty()) {
            return false;
        }
        List<Long> common = groupIdsA.stream().filter(groupIdsB::contains).toList();
        if (common.isEmpty()) {
            return false;
        }
        return chatGroupMapper.selectCount(new LambdaQueryWrapper<ChatGroup>()
                .in(ChatGroup::getId, common)
                .eq(ChatGroup::getGroupStatus, ChatGroup.STATUS_NORMAL)
                .eq(ChatGroup::getAllowNonFriendChat, 1)) > 0;
    }

    /** 校验当前用户在群，返回成员记录 */
    private GroupMember requireInGroup(Long groupId, Long userId) {
        ChatGroup group = chatGroupMapper.selectById(groupId);
        if (group == null) {
            throw new BizException(ErrorCode.GROUP_NOT_FOUND);
        }
        GroupMember m = memberOf(groupId, userId);
        if (m == null || !Objects.equals(GroupMember.STATUS_IN, m.getMemberStatus())) {
            throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
        }
        return m;
    }

    /** 群主或管理员 */
    private boolean isManager(Integer role) {
        return Objects.equals(role, GroupMember.ROLE_OWNER)
                || Objects.equals(role, GroupMember.ROLE_ADMIN);
    }

    /** 构造群通知信封（供单点通知使用） */
    private Map<String, Object> buildGroupNotify(Map<String, Object> data) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "FRIEND_NOTIFY");
        envelope.put("payload", Map.of("action", "GROUP_UPDATED", "data", data));
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());
        return envelope;
    }

    private void notifyMembers(Long groupId, String action, Map<String, Object> data) {
        List<GroupMember> members = groupMemberMapper.selectList(
                new LambdaQueryWrapper<GroupMember>().eq(GroupMember::getGroupId, groupId));
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "FRIEND_NOTIFY");
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", action);
        payload.put("data", data);
        envelope.put("payload", payload);
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());
        sessionManager.sendToUsers(members.stream().map(GroupMember::getUserId).toList(), envelope);
    }
}