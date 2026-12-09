package com.zhibo.wechat.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 注册请求
 */
@Data
public class RegisterRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "账号不能为空")
    @Pattern(regexp = "^[a-zA-Z0-9_]{4,20}$", message = "账号需为 4~20 位字母、数字或下划线")
    private String account;

    @NotBlank(message = "昵称不能为空")
    @Size(min = 1, max = 20, message = "昵称需为 1~20 个字符")
    private String nickname;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "密码需为 8~32 位")
    private String password;

    @NotBlank(message = "确认密码不能为空")
    private String confirmPassword;
}