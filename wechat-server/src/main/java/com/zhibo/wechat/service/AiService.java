package com.zhibo.wechat.service;

import java.util.List;
import java.util.Map;

/**
 * AI 助手服务：配置状态、会话管理、对话上下文编排
 */
public interface AiService {

    /** 单次提问最大长度 */
    int MAX_MESSAGE_LEN = 2000;

    /** AI 助手状态（不含 API Key，仅返回是否已配置） */
    Map<String, Object> status();

    /** 当前用户的 AI 会话列表 */
    List<Map<String, Object>> listConversations();

    /** AI 会话详情（含消息列表） */
    Map<String, Object> conversationDetail(Long id);

    /** 删除 AI 会话 */
    void deleteConversation(Long id);

    /**
     * 对话前置处理：校验配置与入参、落库用户消息、装载上下文。
     *
     * @return 供 Agent 执行的上下文
     */
    PreparedChat prepareChat(Map<String, Object> body);

    /** 落库助手回复（含工具轨迹与跳转指令），并推进会话更新时间 */
    void persistAssistant(Long conversationId, String reply,
                          List<Map<String, Object>> trace,
                          List<Map<String, Object>> navigate,
                          List<String> refresh);

    /**
     * 一次对话的上下文
     *
     * @param conversationId 会话ID（首次提问时新建）
     * @param userId         当前用户ID
     * @param nickname       当前用户昵称
     * @param history        历史上下文（role/content，按时间正序）
     * @param message        本次提问
     */
    record PreparedChat(Long conversationId, Long userId, String nickname,
                        List<Map<String, Object>> history, String message) {
    }
}
