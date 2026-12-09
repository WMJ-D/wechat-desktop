package com.zhibo.wechat.dto.conversation;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 会话摘要（服务端会话列表项）
 * <p>会话按 owner 维度存储，本视图只返回当前登录用户自己名下的会话行。</p>
 */
@Data
@Builder
public class ConversationSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 会话ID：private_&lt;对方用户ID&gt; / group_&lt;群ID&gt; */
    private String conversationId;

    /** 会话类型：PRIVATE / GROUP */
    private String conversationType;

    /** 单聊为对方用户ID，群聊为群ID */
    private Long targetId;

    /** 对方昵称 / 群名称 */
    private String targetName;

    /** 对方头像 / 群头像 */
    private String targetAvatar;

    /** 最后一条消息摘要 */
    private String lastMsgContent;

    /** 最后一条消息ID */
    private Long lastMsgId;

    /** 最后一条消息时间（毫秒时间戳） */
    private Long lastMsgTime;

    /** 未读数：对方发来的未读消息条数 */
    private Integer unreadCount;

    /** 会话状态：ACTIVE 正常 / EXITED 已退群 / DISSOLVED 群已解散 */
    private String status;
}
