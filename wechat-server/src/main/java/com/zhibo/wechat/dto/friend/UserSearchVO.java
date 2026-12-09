package com.zhibo.wechat.dto.friend;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户搜索结果视图
 */
@Data
@Builder
public class UserSearchVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;
    private String account;
    private String nickname;
    private String avatar;
    /** NONE / FRIEND / PENDING_SENT / PENDING_RECEIVED */
    private String relationStatus;
}