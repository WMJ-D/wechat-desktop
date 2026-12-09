package com.zhibo.wechat.dto.conversation;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 标记已读结果
 */
@Data
@Builder
public class ConversationReadVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 会话ID：private_&lt;对方用户ID&gt; / group_&lt;群ID&gt; */
    private String conversationId;

    /** 标记后该会话的未读数（正常为 0） */
    private Integer unreadCount;

    /** 标记后当前用户全部会话的未读总数 */
    private Integer unreadTotal;
}
