package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.friend.GroupNameRequest;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.FriendGroup;
import com.zhibo.wechat.mapper.FriendGroupMapper;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.FriendGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * 好友分组服务实现
 */
@Service
@RequiredArgsConstructor
public class FriendGroupServiceImpl implements FriendGroupService {

    private final FriendGroupMapper friendGroupMapper;
    private final FriendMapper friendMapper;

    @Override
    public Long create(GroupNameRequest req) {
        Long uid = UserContext.requireUserId();
        FriendGroup group = new FriendGroup();
        group.setUserId(uid);
        group.setName(req.getName());
        group.setGroupType(FriendGroup.TYPE_CUSTOM);
        try {
            friendGroupMapper.insert(group);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.GROUP_NAME_DUPLICATED);
        }
        return group.getId();
    }

    @Override
    public void rename(Long groupId, GroupNameRequest req) {
        Long uid = UserContext.requireUserId();
        FriendGroup group = friendGroupMapper.selectById(groupId);
        if (group == null || !Objects.equals(group.getUserId(), uid)) {
            throw new BizException(ErrorCode.FRIEND_GROUP_NOT_FOUND);
        }
        if (Objects.equals(group.getGroupType(), FriendGroup.TYPE_DEFAULT)) {
            throw new BizException(ErrorCode.GROUP_DEFAULT_PROTECTED);
        }
        group.setName(req.getName());
        try {
            friendGroupMapper.updateById(group);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.GROUP_NAME_DUPLICATED);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long groupId) {
        Long uid = UserContext.requireUserId();
        FriendGroup group = friendGroupMapper.selectById(groupId);
        if (group == null || !Objects.equals(group.getUserId(), uid)) {
            throw new BizException(ErrorCode.FRIEND_GROUP_NOT_FOUND);
        }
        if (Objects.equals(group.getGroupType(), FriendGroup.TYPE_DEFAULT)) {
            throw new BizException(ErrorCode.GROUP_DEFAULT_PROTECTED);
        }
        // 将该分组下的好友迁移到默认分组
        FriendGroup defaultGroup = friendGroupMapper.selectOne(new LambdaQueryWrapper<FriendGroup>()
                .eq(FriendGroup::getUserId, uid)
                .eq(FriendGroup::getGroupType, FriendGroup.TYPE_DEFAULT)
                .last("LIMIT 1"));
        if (defaultGroup == null) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "默认分组缺失");
        }
        Friend update = new Friend();
        update.setGroupId(defaultGroup.getId());
        friendMapper.update(update, new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, uid).eq(Friend::getGroupId, groupId));

        friendGroupMapper.deleteById(groupId);
    }

    @Override
    public void moveFriend(Long friendUserId, Long targetGroupId) {
        Long uid = UserContext.requireUserId();
        // 校验目标分组归属
        FriendGroup target = friendGroupMapper.selectById(targetGroupId);
        if (target == null || !Objects.equals(target.getUserId(), uid)) {
            throw new BizException(ErrorCode.FRIEND_GROUP_NOT_FOUND);
        }
        // 校验好友关系
        Friend friend = friendMapper.selectOne(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, uid).eq(Friend::getFriendId, friendUserId).last("LIMIT 1"));
        if (friend == null) {
            throw new BizException(ErrorCode.NOT_FRIEND);
        }
        friend.setGroupId(targetGroupId);
        friendMapper.updateById(friend);
    }
}