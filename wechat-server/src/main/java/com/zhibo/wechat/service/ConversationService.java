package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.conversation.ConversationSummaryVO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话服务（服务端会话摘要与未读数）
 * <p>conversation 表按 owner 维度存储：单聊时收发双方各有一行，
 * 因此未读数必须基于「当前用户自己名下」的会话行计算。</p>
 */
public interface ConversationService {

    /** 当前登录用户的会话摘要列表（按最后消息时间倒序） */
    List<ConversationSummaryVO> listConversations();

    /**
     * 标记会话已读：把该用户在该会话上的已读水位线（last_read_msg_id）
     * 推进到会话当前最后一条消息ID。
     *
     * @param conversationId 会话ID，private_&lt;用户ID&gt; / group_&lt;群ID&gt;
     * @return 标记后该会话的未读数
     */
    int markRead(String conversationId);

    /** 当前登录用户全部会话的未读总数 */
    int unreadTotal();

    /** 确保会话行存在（按 owner 维度），返回会话行ID；不存在则创建 */
    Long ensureConversation(Long ownerId, Integer conversationType, Long targetId);

    /**
     * 更新会话最后一条消息摘要（按 owner 维度，只前进不回退）。
     * 消息投递时需同时维护发送方与接收方（含群成员）名下的会话行。
     */
    void touchConversation(Long ownerId, Integer conversationType, Long targetId,
                           Long msgId, LocalDateTime msgTime);
}
