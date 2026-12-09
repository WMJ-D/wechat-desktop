package com.zhibo.wechat.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.dto.message.ChatMessageRequest;
import com.zhibo.wechat.service.CallService;
import com.zhibo.wechat.service.MessageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * WebSocket 消息分发入口
 * 按 type 路由到 CHAT_MESSAGE / CALL_SIGNAL / ACK 处理器
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IMWebSocketHandler extends TextWebSocketHandler {

    private final WebSocketSessionManager sessionManager;
    private final MessageService messageService;
    private final CallService callService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Long userId = (Long) session.getAttributes().get(WebSocketAuthInterceptor.ATTR_USER_ID);
        if (userId == null) {
            session.close(CloseStatus.NOT_ACCEPTABLE.withReason("未认证"));
            return;
        }
        sessionManager.register(userId, session);
        // 通知上线
        sendSimple(session, "CONNECTED", Map.of("userId", userId, "timestamp", System.currentTimeMillis()));
        // 补投离线消息（异步避免阻塞握手）
        new Thread(() -> {
            try {
                Thread.sleep(500);
                messageService.deliverOfflineMessages(userId);
            } catch (Exception e) {
                log.warn("补投离线消息失败 userId={}", userId, e);
            }
        }, "offline-deliver-" + userId).start();
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Long userId = (Long) session.getAttributes().get(WebSocketAuthInterceptor.ATTR_USER_ID);
        if (userId == null) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(message.getPayload());
            String type = root.path("type").asText("");
            switch (type) {
                case "PING" -> sendSimple(session, "PONG", Map.of("timestamp", System.currentTimeMillis()));
                case "CHAT_MESSAGE" -> handleChatMessage(userId, root);
                case "CALL_SIGNAL" -> handleCallSignal(userId, root);
                case "ACK" -> handleAck(userId, root);
                default -> sendError(session, 8008, "不支持的消息类型: " + type);
            }
        } catch (Exception e) {
            log.warn("处理 WebSocket 消息失败 userId={}, err={}", userId, e.getMessage());
            sendError(session, 8007, "消息格式非法");
        }
    }

    private void handleChatMessage(Long userId, JsonNode root) {
        try {
            ChatMessageRequest req = objectMapper.treeToValue(
                    root.path("payload"), ChatMessageRequest.class);
            messageService.handleChatMessage(userId, req);
        } catch (Exception e) {
            log.warn("处理聊天消息失败 userId={}, err={}", userId, e.getMessage());
            // 给发送方回失败 ACK
            String clientMsgId = root.path("payload").path("clientMsgId").asText("");
            Map<String, Object> ackPayload = new HashMap<>();
            ackPayload.put("clientMsgId", clientMsgId);
            ackPayload.put("status", "FAILED");
            ackPayload.put("errorMsg", e.getMessage());
            ackPayload.put("serverTime", System.currentTimeMillis());
            sendSimple(sessionManager.getSession(userId), "ACK", ackPayload);
        }
    }

    private void handleCallSignal(Long userId, JsonNode root) {
        try {
            JsonNode p = root.path("payload");
            String action = p.path("action").asText("");
            String callId = p.path("callId").asText("");
            Long targetUserId = p.path("targetUserId").isNumber()
                    ? p.path("targetUserId").asLong() : null;
            Integer callType = "VIDEO".equals(p.path("callType").asText()) ? 2 : 1;
            Object data = p.has("data") ? objectMapper.treeToValue(p.path("data"), Object.class) : null;
            callService.handleSignal(userId, action, callId, targetUserId, callType, data);
        } catch (Exception e) {
            log.warn("处理通话信令失败 userId={}, err={}", userId, e.getMessage());
        }
    }

    private void handleAck(Long userId, JsonNode root) {
        // 客户端 ACK：删除离线消息
        long serverMsgId = root.path("payload").path("serverMsgId").asLong(0);
        if (serverMsgId > 0) {
            messageService.ackOfflineMessage(userId, serverMsgId);
        }
    }

    private void sendSimple(WebSocketSession session, String type, Map<String, Object> payload) {
        try {
            Map<String, Object> envelope = new HashMap<>();
            envelope.put("type", type);
            envelope.put("payload", payload);
            envelope.put("timestamp", System.currentTimeMillis());
            envelope.put("msgId", UUID.randomUUID().toString());
            synchronized (session) {
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(envelope)));
            }
        } catch (Exception e) {
            log.warn("发送消息失败", e);
        }
    }

    private void sendError(WebSocketSession session, int code, String message) {
        sendSimple(session, "ERROR", Map.of("code", code, "message", message));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = (Long) session.getAttributes().get(WebSocketAuthInterceptor.ATTR_USER_ID);
        sessionManager.unregister(userId, session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        log.warn("WebSocket 传输异常: {}", exception.getMessage());
        if (session.isOpen()) {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }
}