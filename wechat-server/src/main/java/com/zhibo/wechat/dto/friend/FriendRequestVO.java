package com.zhibo.wechat.dto.friend;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 好友申请视图
 */
@Data
@Builder
public class FriendRequestVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long fromUserId;
    private String fromAccount;
    private String fromNickname;
    private String fromAvatar;
    private String verifyMessage;
    /** 0待处理 1已同意 2已拒绝 */
    private Integer requestStatus;
    private Long requestTime;
}