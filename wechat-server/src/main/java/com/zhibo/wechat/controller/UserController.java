package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.user.ProfileUpdateRequest;
import com.zhibo.wechat.dto.user.UserCardVO;
import com.zhibo.wechat.dto.user.UserProfileVO;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.UserProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 用户资料接口（昵称 / 手机号 / 头像）
 * <p>响应不含 passwordHash。</p>
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserProfileService userProfileService;

    /** 当前登录用户资料 */
    @GetMapping("/profile")
    public Result<UserProfileVO> profile() {
        return Result.ok(userProfileService.profile(UserContext.requireUserId()));
    }

    /** 用户资料卡（聊天头像/昵称点击、共同群、可见动态缩略图） */
    @GetMapping("/{userId}/card")
    public Result<UserCardVO> card(@org.springframework.web.bind.annotation.PathVariable Long userId) {
        return Result.ok(userProfileService.card(UserContext.requireUserId(), userId));
    }

    /** 修改资料：昵称（可选，1~20 字符）、手机号（可选，空字符串表示解绑） */
    @PutMapping("/profile")
    public Result<UserProfileVO> update(@Valid @RequestBody ProfileUpdateRequest req) {
        return Result.ok(userProfileService.update(UserContext.requireUserId(), req));
    }

    /** 上传头像：multipart/form-data 的 file 字段 */
    @PostMapping("/avatar")
    public Result<Map<String, String>> uploadAvatar(@RequestParam("file") MultipartFile file)
            throws IOException {
        String avatar = userProfileService.uploadAvatar(UserContext.requireUserId(), file);
        return Result.ok(Map.of("avatar", avatar));
    }
}
