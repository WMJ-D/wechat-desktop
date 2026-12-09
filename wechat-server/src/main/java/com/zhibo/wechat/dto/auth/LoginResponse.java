package com.zhibo.wechat.dto.auth;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 登录响应
 */
@Data
@Builder
public class LoginResponse implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String token;
    private Long userId;
    private String account;
    private String nickname;
    private String avatar;
    /** WebSocket 连接地址（含 token 参数占位） */
    private String wsUrl;
}