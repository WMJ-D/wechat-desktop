package com.zhibo.wechat.dto.friend;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 移动好友分组请求
 */
@Data
public class MoveFriendGroupRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @NotNull(message = "目标分组不能为空")
    private Long groupId;
}