package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.config.AiProperties;
import com.zhibo.wechat.entity.AiConversation;
import com.zhibo.wechat.entity.AiMessage;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.AiConversationMapper;
import com.zhibo.wechat.mapper.AiMessageMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.AiService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 助手服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiServiceImpl implements AiService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_TITLE_LEN = 30;

    private final AiProperties properties;
    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final UserMapper userMapper;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> status() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", properties.isEnabled());
        data.put("configured", properties.configured());
        data.put("available", properties.available());
        // 仅暴露模型名，API Key 与接口地址不返回客户端
        data.put("model", properties.getModel() == null ? "" : properties.getModel());
        return data;
    }

    @Override
    public List<Map<String, Object>> listConversations() {
        Long uid = UserContext.requireUserId();
        List<AiConversation> rows = conversationMapper.selectList(new LambdaQueryWrapper<AiConversation>()
                .eq(AiConversation::getUserId, uid)
                .orderByDesc(AiConversation::getUpdateTime)
                .orderByDesc(AiConversation::getId)
                .last("LIMIT 50"));
        List<Map<String, Object>> list = new ArrayList<>(rows.size());
        for (AiConversation row : rows) {
            list.add(toConversationMap(row));
        }
        return list;
    }

    @Override
    public Map<String, Object> conversationDetail(Long id) {
        Long uid = UserContext.requireUserId();
        AiConversation conv = requireOwned(uid, id);
        List<AiMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AiMessage>()
                .eq(AiMessage::getConversationId, conv.getId())
                .orderByAsc(AiMessage::getId));
        List<Map<String, Object>> messages = new ArrayList<>(rows.size());
        for (AiMessage m : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("role", m.getRole());
            item.put("content", m.getContent());
            item.put("meta", parseMeta(m.getMeta()));
            item.put("createdAt", m.getCreateTime() == null ? null : DATE_TIME.format(m.getCreateTime()));
            messages.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("conversation", toConversationMap(conv));
        data.put("messages", messages);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteConversation(Long id) {
        Long uid = UserContext.requireUserId();
        AiConversation conv = requireOwned(uid, id);
        messageMapper.delete(new LambdaQueryWrapper<AiMessage>()
                .eq(AiMessage::getConversationId, conv.getId()));
        conversationMapper.deleteById(conv.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PreparedChat prepareChat(Map<String, Object> body) {
        Long uid = UserContext.requireUserId();
        Map<String, Object> payload = body == null ? Map.of() : body;
        String message = payload.get("message") == null ? "" : String.valueOf(payload.get("message")).trim();
        if (message.isEmpty() || message.length() > MAX_MESSAGE_LEN) {
            throw new BizException(ErrorCode.AI_MESSAGE_INVALID,
                    "提问内容需为 1~" + MAX_MESSAGE_LEN + " 字");
        }
        if (!properties.isEnabled()) {
            throw new BizException(ErrorCode.AI_DISABLED);
        }
        if (!properties.configured()) {
            throw new BizException(ErrorCode.AI_NOT_CONFIGURED);
        }

        Long conversationId = toLong(payload.get("conversationId"));
        AiConversation conv = conversationId == null || conversationId <= 0
                ? null : findOwned(uid, conversationId);
        if (conv == null) {
            conv = new AiConversation();
            conv.setUserId(uid);
            conv.setTitle(titleOf(message));
            conversationMapper.insert(conv);
        }
        conversationId = conv.getId();

        int historyLimit = Math.max(1, properties.getHistoryLimit());
        List<AiMessage> rows = messageMapper.selectList(new LambdaQueryWrapper<AiMessage>()
                .eq(AiMessage::getConversationId, conversationId)
                .in(AiMessage::getRole, AiMessage.ROLE_USER, AiMessage.ROLE_ASSISTANT)
                .orderByDesc(AiMessage::getId)
                .last("LIMIT " + historyLimit));
        List<Map<String, Object>> history = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            AiMessage m = rows.get(i);
            if (m.getContent() != null && !m.getContent().isBlank()) {
                history.add(Map.of("role", m.getRole(), "content", m.getContent()));
            }
        }

        AiMessage userMsg = new AiMessage();
        userMsg.setConversationId(conversationId);
        userMsg.setRole(AiMessage.ROLE_USER);
        userMsg.setContent(message);
        messageMapper.insert(userMsg);

        User user = userMapper.selectById(uid);
        return new PreparedChat(conversationId, uid,
                user == null ? "" : user.getNickname(), history, message);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void persistAssistant(Long conversationId, String reply,
                                 List<Map<String, Object>> trace,
                                 List<Map<String, Object>> navigate,
                                 List<String> refresh) {
        AiMessage msg = new AiMessage();
        msg.setConversationId(conversationId);
        msg.setRole(AiMessage.ROLE_ASSISTANT);
        msg.setContent(reply);
        msg.setMeta(toJson(Map.of(
                "trace", trace == null ? List.of() : trace,
                "navigate", navigate == null ? List.of() : navigate,
                "refresh", refresh == null ? List.of() : refresh
        )));
        messageMapper.insert(msg);

        AiConversation conv = conversationMapper.selectById(conversationId);
        if (conv != null) {
            conv.setUpdateTime(LocalDateTime.now());
            conversationMapper.updateById(conv);
        }
    }

    // ==================== 内部方法 ====================

    private AiConversation findOwned(Long uid, Long id) {
        return conversationMapper.selectOne(new LambdaQueryWrapper<AiConversation>()
                .eq(AiConversation::getId, id)
                .eq(AiConversation::getUserId, uid)
                .last("LIMIT 1"));
    }

    private AiConversation requireOwned(Long uid, Long id) {
        AiConversation conv = id == null ? null : findOwned(uid, id);
        if (conv == null) {
            throw new BizException(ErrorCode.AI_CONVERSATION_NOT_FOUND);
        }
        return conv;
    }

    private Map<String, Object> toConversationMap(AiConversation row) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", row.getId());
        item.put("title", row.getTitle());
        item.put("createdAt", row.getCreateTime() == null ? null : DATE_TIME.format(row.getCreateTime()));
        item.put("updatedAt", row.getUpdateTime() == null ? null : DATE_TIME.format(row.getUpdateTime()));
        return item;
    }

    private String titleOf(String message) {
        String title = message.replaceAll("\\s+", " ").trim();
        if (title.isEmpty()) {
            return "新对话";
        }
        return title.length() > MAX_TITLE_LEN ? title.substring(0, MAX_TITLE_LEN) : title;
    }

    private Object parseMeta(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, Object.class);
        } catch (Exception error) {
            return null;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception error) {
            log.warn("[ai] meta 序列化失败", error);
            return null;
        }
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Exception error) {
            return null;
        }
    }
}
