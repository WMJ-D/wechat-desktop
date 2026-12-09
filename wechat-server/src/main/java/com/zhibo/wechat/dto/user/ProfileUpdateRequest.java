package com.zhibo.wechat.dto.user;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 修改本人资料请求
 * <p>手机号三态语义：不传 = 保持不变；传空字符串 = 解绑；传合法手机号 = 绑定。</p>
 */
@Data
public class ProfileUpdateRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 昵称（可选，1~20 个字符） */
    @Size(min = 1, max = 20, message = "昵称需为 1~20 个字符")
    private String nickname;

    /** 手机号（可选）：不传表示保持原值；传空字符串表示解绑 */
    private String phone;
}
