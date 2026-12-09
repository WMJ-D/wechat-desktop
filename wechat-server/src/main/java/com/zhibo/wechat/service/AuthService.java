package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.auth.LoginRequest;
import com.zhibo.wechat.dto.auth.LoginResponse;
import com.zhibo.wechat.dto.auth.RegisterRequest;

/**
 * 认证服务
 */
public interface AuthService {

    /** 用户注册：创建用户 + 默认分组（同一事务） */
    Long register(RegisterRequest req);

    /** 用户登录：签发 JWT + 返回 wsUrl */
    LoginResponse login(LoginRequest req);

    /** 退出登录：令牌入黑名单 */
    void logout();
}