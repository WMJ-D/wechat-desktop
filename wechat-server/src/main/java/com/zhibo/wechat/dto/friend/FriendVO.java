package com.zhibo.wechat.dto.friend;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 好友信息视图
 */
@Data
@Builder
public class FriendVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;
    private String account;
    private String nickname;
    private String avatar;
    private Long groupId;
    private String groupName;
    private String remark;
    /** 在线状态（由 WebSocket 管理器填充） */
    private Boolean online;
}