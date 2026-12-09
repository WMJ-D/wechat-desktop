package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.friend.FriendGroupVO;
import com.zhibo.wechat.dto.friend.FriendRequestHandle;
import com.zhibo.wechat.dto.friend.FriendRequestSend;
import com.zhibo.wechat.dto.friend.FriendRequestVO;
import com.zhibo.wechat.dto.friend.UserSearchVO;

import java.util.List;

/**
 * 好友服务
 */
public interface FriendService {

    /** 搜索用户（账号精确 / 昵称模糊） */
    List<UserSearchVO> search(String keyword, String type);

    /** 获取本人好友列表（按分组组织） */
    List<FriendGroupVO> listMyFriends();

    /** 发送好友申请 */
    Long sendRequest(FriendRequestSend req);

    /** 待处理申请列表 */
    List<FriendRequestVO> listPendingRequests();

    /** 处理好友申请（ACCEPT/REJECT） */
    void handleRequest(Long requestId, FriendRequestHandle req);

    /** 删除好友（双向解除） */
    void deleteFriend(Long friendUserId);

    /**
     * 设置好友备注（仅自己可见，≤64 字；传空视为清除备注）
     */
    void updateRemark(Long friendUserId, String remark);

    /** 是否好友 */
    boolean isFriend(Long userId, Long friendId);
}