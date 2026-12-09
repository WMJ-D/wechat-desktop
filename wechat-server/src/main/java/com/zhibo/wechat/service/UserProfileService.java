package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.user.ProfileUpdateRequest;
import com.zhibo.wechat.dto.user.UserCardVO;
import com.zhibo.wechat.dto.user.UserProfileVO;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * 用户资料服务（昵称 / 手机号 / 头像）
 */
public interface UserProfileService {

    /** 查询本人资料 */
    UserProfileVO profile(Long userId);

    /** 查看他人资料卡（remark / 共同群 / 可见动态缩略图） */
    UserCardVO card(Long currentUserId, Long targetUserId);

    /** 修改本人资料：昵称、手机号（手机号仅判重，不做验证码校验） */
    UserProfileVO update(Long userId, ProfileUpdateRequest req);

    /** 上传头像：保存文件并更新 user.avatar，返回可访问URL */
    String uploadAvatar(Long userId, MultipartFile file) throws IOException;
}
