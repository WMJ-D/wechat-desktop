package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.friend.GroupNameRequest;

/**
 * 好友分组服务
 */
public interface FriendGroupService {

    /** 新建自定义分组 */
    Long create(GroupNameRequest req);

    /** 重命名分组（默认分组禁止） */
    void rename(Long groupId, GroupNameRequest req);

    /** 删除分组（好友迁移至默认分组） */
    void delete(Long groupId);

    /** 移动好友到指定分组 */
    void moveFriend(Long friendUserId, Long targetGroupId);
}