package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.friend.FriendGroupVO;
import com.zhibo.wechat.dto.friend.FriendRequestHandle;
import com.zhibo.wechat.dto.friend.FriendRequestSend;
import com.zhibo.wechat.dto.friend.FriendRequestVO;
import com.zhibo.wechat.dto.friend.MoveFriendGroupRequest;
import com.zhibo.wechat.dto.friend.UserSearchVO;
import com.zhibo.wechat.service.FriendGroupService;
import com.zhibo.wechat.service.FriendService;
import jakarta.validation.Valid;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 好友接口
 */
@RestController
@RequestMapping("/api/v1/friends")
@RequiredArgsConstructor
public class FriendController {

    private final FriendService friendService;
    private final FriendGroupService friendGroupService;

    /** 搜索用户 */
    @GetMapping("/search")
    public Result<List<UserSearchVO>> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "account") String type) {
        return Result.ok(friendService.search(keyword, type));
    }

    /** 好友列表（按分组） */
    @GetMapping
    public Result<List<FriendGroupVO>> list() {
        return Result.ok(friendService.listMyFriends());
    }

    /** 发送好友申请 */
    @PostMapping("/requests")
    public Result<Map<String, Long>> sendRequest(@Valid @RequestBody FriendRequestSend req) {
        Long id = friendService.sendRequest(req);
        return Result.ok("申请已发送", Map.of("requestId", id));
    }

    /** 待处理申请列表 */
    @GetMapping("/requests/pending")
    public Result<List<FriendRequestVO>> pendingRequests() {
        return Result.ok(friendService.listPendingRequests());
    }

    /** 处理好友申请 */
    @PutMapping("/requests/{requestId}")
    public Result<Void> handleRequest(
            @PathVariable Long requestId,
            @Valid @RequestBody FriendRequestHandle req) {
        friendService.handleRequest(requestId, req);
        return Result.ok("处理完成", null);
    }

    /** 删除好友 */
    @DeleteMapping("/{friendUserId}")
    public Result<Void> deleteFriend(@PathVariable Long friendUserId) {
        friendService.deleteFriend(friendUserId);
        return Result.ok("已删除", null);
    }

    /** 移动好友到分组 */
    @PutMapping("/{friendUserId}/group")
    public Result<Void> moveFriend(
            @PathVariable Long friendUserId,
            @Valid @RequestBody MoveFriendGroupRequest req) {
        friendGroupService.moveFriend(friendUserId, req.getGroupId());
        return Result.ok();
    }

    /** 设置好友备注（仅自己可见，≤64 字；空串表示清除） */
    @PutMapping("/{friendUserId}/remark")
    public Result<Void> updateRemark(
            @PathVariable Long friendUserId,
            @RequestBody RemarkRequest req) {
        friendService.updateRemark(friendUserId, req.getRemark());
        return Result.ok();
    }

    @Data
    public static class RemarkRequest implements Serializable {
        private String remark;
    }
}