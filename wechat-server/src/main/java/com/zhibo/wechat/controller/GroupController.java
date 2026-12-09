package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.friend.GroupNameRequest;
import com.zhibo.wechat.service.FriendGroupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 好友分组接口
 */
@RestController
@RequestMapping("/api/v1/groups")
@RequiredArgsConstructor
public class GroupController {

    private final FriendGroupService friendGroupService;

    @PostMapping
    public Result<Map<String, Long>> create(@Valid @RequestBody GroupNameRequest req) {
        Long id = friendGroupService.create(req);
        return Result.ok(Map.of("groupId", id));
    }

    @PutMapping("/{id}")
    public Result<Void> rename(@PathVariable Long id, @Valid @RequestBody GroupNameRequest req) {
        friendGroupService.rename(id, req);
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        friendGroupService.delete(id);
        return Result.ok();
    }
}