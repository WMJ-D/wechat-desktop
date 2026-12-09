package com.zhibo.wechat.dto.friend;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 好友申请处理请求
 */
@Data
public class FriendRequestHandle implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotBlank(message = "操作类型不能为空")
    @Pattern(regexp = "^(ACCEPT|REJECT)$", message = "操作类型仅支持 ACCEPT/REJECT")
    private String action;
}