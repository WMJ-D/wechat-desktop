package com.zhibo.wechat.dto.friend;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 好友申请发送请求
 */
@Data
public class FriendRequestSend implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @jakarta.validation.constraints.NotNull(message = "目标用户不能为空")
    private Long targetUserId;

    @Size(max = 100, message = "验证说明不能超过 100 字")
    private String message;
}