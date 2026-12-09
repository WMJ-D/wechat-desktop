package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.message.ChatMessageRequest;
import com.zhibo.wechat.dto.message.MessageVO;
import com.zhibo.wechat.entity.Message;

import java.util.List;

/**
 * 消息服务
 */
public interface MessageService {

    /**
     * 处理 WebSocket 聊天消息：
     * 1) 按 clientMsgId 幂等去重
     * 2) 校验好友/群成员身份
     * 3) 持久化消息
     * 4) ACK 给发送方
     * 5) 在线投递或写离线表
     */
    void handleChatMessage(Long senderId, ChatMessageRequest req);

    /**
     * 转发已有消息：服务端按源消息复制内容与媒体，避免客户端丢失 mediaInfo 导致图片/文件转发失败。
     *
     * @param sourceMsgId 源消息 ID（serverMsgId）
     * @param conversationType 目标会话类型 PRIVATE / GROUP
     * @param targetId 目标用户 / 群 ID
     */
    void forwardMessage(Long senderId, Long sourceMsgId, String conversationType, Long targetId);

    /** 历史消息游标分页 */
    List<MessageVO> history(String conversationType, Long targetId, Long beforeMsgId, int limit);

    /**
     * 按天窗口查询消息：取 anchorTime 所在自然日起、往前 spanDays 天区间内的消息，
     * 用于「聊天框一次查 2 天内容、滚动继续加载」。
     *
     * @param anchorTime 锚点时间（毫秒时间戳）；为空取最新消息
     * @param spanDays   窗口天数（默认 2）
     */
    List<MessageVO> historyWindow(String conversationType, Long targetId,
                                  Long anchorTime, int spanDays, int limit);

    /**
     * 历史聊天记录分类检索。
     *
     * @param category 分类：ALL / FILE / IMAGE_VIDEO / LINK / DATE / MEMBER
     * @param keyword  文本关键字（LINK 可传空）
     * @param senderId MEMBER 分类下按发送者过滤
     * @param date     指定日期（yyyy-MM-dd，DATE 分类使用）
     */
    List<MessageVO> records(String conversationType, Long targetId, String category,
                            String keyword, Long senderId, String date,
                            Long beforeId, int limit);

    /** 补投离线消息（登录建连后调用） */
    void deliverOfflineMessages(Long userId);

    /** 客户端 ACK：删除已投递的离线消息 */
    void ackOfflineMessage(Long userId, Long serverMsgId);

    /**
     * 撤回消息：仅发送者本人可撤回，且需在发送后 2 分钟内。
     * 撤回后消息内容置为占位文案，并向双方推送更新。
     */
    void recall(Long userId, String clientMsgId);
}