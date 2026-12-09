package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.group.GroupMemberVO;
import com.zhibo.wechat.dto.group.GroupSettingsVO;
import com.zhibo.wechat.dto.group.GroupSummaryVO;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.service.ChatGroupService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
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
 * 群聊接口
 */
@RestController
@RequestMapping("/api/v1/groups-chat")
@RequiredArgsConstructor
public class ChatGroupController {

    private final ChatGroupService chatGroupService;

    @PostMapping
    public Result<Map<String, Long>> create(@Validated @RequestBody CreateGroupRequest req) {
        Long id = chatGroupService.createGroup(req.getName(), req.getMemberIds());
        return Result.ok(Map.of("groupId", id));
    }

    /** 我加入的群列表 */
    @GetMapping
    public Result<List<GroupSummaryVO>> myGroups() {
        return Result.ok(chatGroupService.myGroups());
    }

    @GetMapping("/{id}")
    public Result<ChatGroup> detail(@PathVariable Long id) {
        return Result.ok(chatGroupService.detail(id));
    }

    @GetMapping("/{id}/members")
    public Result<List<GroupMember>> members(@PathVariable Long id) {
        return Result.ok(chatGroupService.members(id));
    }

    @PostMapping("/{id}/members")
    public Result<Void> invite(@PathVariable Long id, @Validated @RequestBody InviteRequest req) {
        chatGroupService.invite(id, req.getUserIds());
        return Result.ok();
    }

    /** 群设置详情（含成员列表、我的角色与群昵称） */
    @GetMapping("/{id}/settings")
    public Result<GroupSettingsVO> settings(@PathVariable Long id) {
        return Result.ok(chatGroupService.settings(id));
    }

    /** 更新群设置：名称 / 公告 / 非好友直聊开关 / 我在本群的昵称 */
    @PutMapping("/{id}/settings")
    public Result<Void> updateSettings(
            @PathVariable Long id,
            @RequestBody UpdateSettingsRequest req) {
        chatGroupService.updateSettings(id, req.getName(), req.getNotice(),
                req.getAllowNonFriendChat(), req.getMyGroupNickname());
        return Result.ok();
    }

    /** 设置 / 取消管理员（仅群主） */
    @PutMapping("/{id}/members/{userId}/admin")
    public Result<Void> setAdmin(
            @PathVariable Long id,
            @PathVariable Long userId,
            @RequestParam(defaultValue = "true") boolean admin) {
        chatGroupService.setAdmin(id, userId, admin);
        return Result.ok();
    }

    /** 移除群成员（群主/管理员） */
    @DeleteMapping("/{id}/members/{userId}")
    public Result<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        chatGroupService.removeMember(id, userId);
        return Result.ok();
    }

    /** 添加成员（群主/管理员，允许非好友） */
    @PostMapping("/{id}/members/add")
    public Result<Void> addMembers(
            @PathVariable Long id,
            @Validated @RequestBody InviteRequest req) {
        chatGroupService.addMembers(id, req.getUserIds());
        return Result.ok();
    }

    @DeleteMapping("/{id}/exit")
    public Result<Void> exit(@PathVariable Long id) {
        chatGroupService.exit(id);
        return Result.ok();
    }

    @DeleteMapping("/{id}/dismiss")
    public Result<Void> dismiss(@PathVariable Long id) {
        chatGroupService.dismiss(id);
        return Result.ok();
    }

    @Data
    public static class CreateGroupRequest implements Serializable {
        @NotBlank(message = "群名称不能为空")
        @Size(max = 30)
        private String name;
        @NotEmpty(message = "至少选择 2 名好友")
        private List<Long> memberIds;
    }

    @Data
    public static class InviteRequest implements Serializable {
        @NotEmpty
        private List<Long> userIds;
    }

    @Data
    public static class UpdateSettingsRequest implements Serializable {
        /** 群名称（null 表示不修改） */
        private String name;
        /** 群公告（null 表示不修改，空串表示清空） */
        private String notice;
        /** 非好友直聊开关：0关闭 1开启（null 表示不修改） */
        private Integer allowNonFriendChat;
        /** 我在本群的昵称（null 表示不修改，空串表示清空） */
        private String myGroupNickname;
    }
}