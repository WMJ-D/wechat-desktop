package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.friend.FriendGroupVO;
import com.zhibo.wechat.dto.friend.FriendRequestHandle;
import com.zhibo.wechat.dto.friend.FriendRequestSend;
import com.zhibo.wechat.dto.friend.FriendRequestVO;
import com.zhibo.wechat.dto.friend.FriendVO;
import com.zhibo.wechat.dto.friend.UserSearchVO;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.FriendGroup;
import com.zhibo.wechat.entity.FriendRequest;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.FriendGroupMapper;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.mapper.FriendRequestMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.FriendService;
import com.zhibo.wechat.websocket.WebSocketSessionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 好友服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FriendServiceImpl implements FriendService {

    private final UserMapper userMapper;
    private final FriendMapper friendMapper;
    private final FriendGroupMapper friendGroupMapper;
    private final FriendRequestMapper friendRequestMapper;
    private final WebSocketSessionManager sessionManager;

    @Override
    public List<UserSearchVO> search(String keyword, String type) {
        if (!StringUtils.hasText(keyword)) {
            return new ArrayList<>();
        }
        Long currentUid = UserContext.requireUserId();
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if ("account".equals(type)) {
            wrapper.eq(User::getAccount, keyword);
        } else {
            wrapper.like(User::getNickname, keyword).last("LIMIT 20");
        }
        wrapper.eq(User::getStatus, 1);
        List<User> users = userMapper.selectList(wrapper);

        return users.stream()
                .filter(u -> !Objects.equals(u.getId(), currentUid))
                .map(u -> UserSearchVO.builder()
                        .userId(u.getId())
                        .account(u.getAccount())
                        .nickname(u.getNickname())
                        .avatar(u.getAvatar())
                        .relationStatus(relationStatus(currentUid, u.getId()))
                        .build())
                .collect(Collectors.toList());
    }

    private String relationStatus(Long currentUid, Long targetUid) {
        // 已是好友
        Long friendCount = friendMapper.selectCount(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, currentUid).eq(Friend::getFriendId, targetUid));
        if (friendCount != null && friendCount > 0) {
            return "FRIEND";
        }
        // 我发出的待处理
        Long sent = friendRequestMapper.selectCount(new LambdaQueryWrapper<FriendRequest>()
                .eq(FriendRequest::getFromUserId, currentUid)
                .eq(FriendRequest::getToUserId, targetUid)
                .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING));
        if (sent != null && sent > 0) {
            return "PENDING_SENT";
        }
        // 我收到的待处理
        Long received = friendRequestMapper.selectCount(new LambdaQueryWrapper<FriendRequest>()
                .eq(FriendRequest::getFromUserId, targetUid)
                .eq(FriendRequest::getToUserId, currentUid)
                .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING));
        if (received != null && received > 0) {
            return "PENDING_RECEIVED";
        }
        return "NONE";
    }

    @Override
    public List<FriendGroupVO> listMyFriends() {
        Long uid = UserContext.requireUserId();
        // 所有分组
        List<FriendGroup> groups = friendGroupMapper.selectList(
                new LambdaQueryWrapper<FriendGroup>()
                        .eq(FriendGroup::getUserId, uid)
                        .orderByAsc(FriendGroup::getSort)
                        .orderByAsc(FriendGroup::getId));
        // 所有好友
        List<Friend> friends = friendMapper.selectList(
                new LambdaQueryWrapper<Friend>().eq(Friend::getUserId, uid));
        // 好友ID → 用户信息
        Map<Long, User> userMap = new HashMap<>();
        if (!friends.isEmpty()) {
            List<Long> friendIds = friends.stream().map(Friend::getFriendId).toList();
            userMapper.selectBatchIds(friendIds).forEach(u -> userMap.put(u.getId(), u));
        }
        // 按分组聚合
        Map<Long, List<FriendVO>> groupFriends = new HashMap<>();
        for (Friend f : friends) {
            User fu = userMap.get(f.getFriendId());
            if (fu == null) continue;
            FriendVO vo = FriendVO.builder()
                    .userId(fu.getId())
                    .account(fu.getAccount())
                    .nickname(fu.getNickname())
                    .avatar(fu.getAvatar())
                    .groupId(f.getGroupId())
                    .remark(f.getRemark())
                    .online(sessionManager.isOnline(fu.getId()))
                    .build();
            groupFriends.computeIfAbsent(f.getGroupId(), k -> new ArrayList<>()).add(vo);
        }
        return groups.stream().map(g -> FriendGroupVO.builder()
                .id(g.getId())
                .name(g.getName())
                .groupType(g.getGroupType())
                .sort(g.getSort())
                .friends(groupFriends.getOrDefault(g.getId(), new ArrayList<>()))
                .build()).collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long sendRequest(FriendRequestSend req) {
        Long fromUid = UserContext.requireUserId();
        Long toUid = req.getTargetUserId();

        if (Objects.equals(fromUid, toUid)) {
            throw new BizException(ErrorCode.CANNOT_ADD_SELF);
        }
        User target = userMapper.selectById(toUid);
        if (target == null || target.getStatus() != 1) {
            throw new BizException(ErrorCode.USER_NOT_FOUND);
        }
        // 已是好友
        Long exists = friendMapper.selectCount(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, fromUid).eq(Friend::getFriendId, toUid));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.ALREADY_FRIEND);
        }
        // 已有待处理申请
        Long pending = friendRequestMapper.selectCount(new LambdaQueryWrapper<FriendRequest>()
                .eq(FriendRequest::getFromUserId, fromUid)
                .eq(FriendRequest::getToUserId, toUid)
                .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING));
        if (pending != null && pending > 0) {
            throw new BizException(ErrorCode.REQUEST_PENDING);
        }

        FriendRequest entity = new FriendRequest();
        entity.setFromUserId(fromUid);
        entity.setToUserId(toUid);
        entity.setVerifyMessage(req.getMessage());
        entity.setRequestStatus(FriendRequest.STATUS_PENDING);
        entity.setRequestTime(LocalDateTime.now());
        friendRequestMapper.insert(entity);

        // WebSocket 通知接收方
        User fromUser = userMapper.selectById(fromUid);
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "FRIEND_NOTIFY");
        payload.put("payload", Map.of(
                "action", "REQUEST_RECEIVED",
                "requestId", entity.getId(),
                "fromUserId", fromUid,
                "fromNickname", fromUser.getNickname(),
                "verifyMessage", req.getMessage() == null ? "" : req.getMessage()));
        payload.put("timestamp", System.currentTimeMillis());
        payload.put("msgId", java.util.UUID.randomUUID().toString());
        sessionManager.sendToUser(toUid, payload);
        return entity.getId();
    }

    @Override
    public List<FriendRequestVO> listPendingRequests() {
        Long uid = UserContext.requireUserId();
        List<FriendRequest> list = friendRequestMapper.selectList(
                new LambdaQueryWrapper<FriendRequest>()
                        .eq(FriendRequest::getToUserId, uid)
                        .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING)
                        .orderByDesc(FriendRequest::getRequestTime));
        if (list.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> fromIds = list.stream().map(FriendRequest::getFromUserId).toList();
        Map<Long, User> userMap = userMapper.selectBatchIds(fromIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        return list.stream().map(r -> {
            User from = userMap.get(r.getFromUserId());
            return FriendRequestVO.builder()
                    .id(r.getId())
                    .fromUserId(r.getFromUserId())
                    .fromAccount(from == null ? "" : from.getAccount())
                    .fromNickname(from == null ? "" : from.getNickname())
                    .fromAvatar(from == null ? null : from.getAvatar())
                    .verifyMessage(r.getVerifyMessage())
                    .requestStatus(r.getRequestStatus())
                    .requestTime(toMillis(r.getRequestTime()))
                    .build();
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleRequest(Long requestId, FriendRequestHandle req) {
        Long uid = UserContext.requireUserId();
        FriendRequest request = friendRequestMapper.selectById(requestId);
        if (request == null || !Objects.equals(request.getToUserId(), uid)
                || request.getRequestStatus() != FriendRequest.STATUS_PENDING) {
            throw new BizException(ErrorCode.REQUEST_NOT_FOUND);
        }
        // 更新申请状态
        request.setRequestStatus("ACCEPT".equals(req.getAction())
                ? FriendRequest.STATUS_ACCEPTED : FriendRequest.STATUS_REJECTED);
        request.setHandleTime(LocalDateTime.now());
        friendRequestMapper.updateById(request);

        if ("ACCEPT".equals(req.getAction())) {
            Long aUid = request.getFromUserId();
            Long bUid = request.getToUserId();
            // 双向建立好友，各归入默认分组
            Long aDefaultGroup = findDefaultGroup(aUid);
            Long bDefaultGroup = findDefaultGroup(bUid);
            insertFriend(aUid, bUid, aDefaultGroup);
            insertFriend(bUid, aUid, bDefaultGroup);

            // 通知双方
            notifyFriendChanged(aUid, "REQUEST_ACCEPTED", bUid);
            notifyFriendChanged(bUid, "REQUEST_ACCEPTED", aUid);
        } else {
            notifyFriendChanged(request.getFromUserId(), "REQUEST_REJECTED", uid);
        }
    }

    private void insertFriend(Long userId, Long friendId, Long groupId) {
        Long count = friendMapper.selectCount(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, userId).eq(Friend::getFriendId, friendId));
        if (count != null && count > 0) {
            return;
        }
        Friend f = new Friend();
        f.setUserId(userId);
        f.setFriendId(friendId);
        f.setGroupId(groupId);
        friendMapper.insert(f);
    }

    private Long findDefaultGroup(Long userId) {
        FriendGroup g = friendGroupMapper.selectOne(new LambdaQueryWrapper<FriendGroup>()
                .eq(FriendGroup::getUserId, userId)
                .eq(FriendGroup::getGroupType, FriendGroup.TYPE_DEFAULT)
                .last("LIMIT 1"));
        if (g == null) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "默认分组缺失");
        }
        return g.getId();
    }

    private void notifyFriendChanged(Long targetUid, String action, Long peerUid) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "FRIEND_NOTIFY");
        payload.put("payload", Map.of("action", action, "peerUserId", peerUid));
        payload.put("timestamp", System.currentTimeMillis());
        payload.put("msgId", java.util.UUID.randomUUID().toString());
        sessionManager.sendToUser(targetUid, payload);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFriend(Long friendUserId) {
        Long uid = UserContext.requireUserId();
        // 双向删除
        friendMapper.delete(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, uid).eq(Friend::getFriendId, friendUserId));
        friendMapper.delete(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, friendUserId).eq(Friend::getFriendId, uid));
        notifyFriendChanged(friendUserId, "FRIEND_DELETED", uid);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateRemark(Long friendUserId, String remark) {
        Long uid = UserContext.requireUserId();
        Friend friend = friendMapper.selectOne(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, uid)
                .eq(Friend::getFriendId, friendUserId)
                .last("LIMIT 1"));
        if (friend == null) {
            throw new BizException(ErrorCode.NOT_FRIEND);
        }
        String value = remark == null ? null : remark.trim();
        if (value != null && value.length() > 64) {
            throw new BizException(ErrorCode.PARAM_ERROR, "备注不能超过 64 个字符");
        }
        friend.setRemark(value == null || value.isEmpty() ? null : value);
        friendMapper.updateById(friend);
    }

    @Override
    public boolean isFriend(Long userId, Long friendId) {
        Long count = friendMapper.selectCount(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, userId).eq(Friend::getFriendId, friendId));
        return count != null && count > 0;
    }

    private Long toMillis(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}