package com.zhibo.wechat.dto.conversation;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 未读总数（侧栏角标）
 */
@Data
@Builder
public class UnreadTotalVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 全部会话未读消息总数 */
    private Integer unreadTotal;
}
