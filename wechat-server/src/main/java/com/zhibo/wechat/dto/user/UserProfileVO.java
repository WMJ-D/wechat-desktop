package com.zhibo.wechat.dto.user;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 当前用户资料视图（不含密码哈希）
 */
@Data
@Builder
public class UserProfileVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 用户ID */
    private Long userId;

    /** 登录账号 */
    private String account;

    /** 昵称 */
    private String nickname;

    /** 头像URL（可直接用于 &lt;img src&gt;） */
    private String avatar;

    /** 绑定手机号；未绑定为 null */
    private String phone;

    /** 注册时间（毫秒时间戳） */
    private Long createTime;
}
