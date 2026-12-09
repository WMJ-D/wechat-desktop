package com.zhibo.wechat.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WebSocket 会话管理器：用户-连接映射、定向发送、广播、心跳超时
 */
@Slf4j
@Component
public class WebSocketSessionManager {

    /** userId → WebSocketSession（首版单连接，多端登录互踢） */
    private final Map<Long, WebSocketSession> userSessions = new ConcurrentHashMap<>();

    private final ObjectMapper objectMapper = new ObjectMapper();

    public void register(Long userId, WebSocketSession session) {
        WebSocketSession old = userSessions.put(userId, session);
        if (old != null && old.isOpen() && !old.getId().equals(session.getId())) {
            try {
                old.close();
                log.info("用户 {} 旧连接被新连接替换", userId);
            } catch (IOException e) {
                log.warn("关闭旧连接失败", e);
            }
        }
        log.info("用户 {} 建立 WebSocket 连接，当前在线 {}", userId, userSessions.size());
    }

    public void unregister(Long userId, WebSocketSession session) {
        if (userId == null) return;
        // 只移除自己，避免误删新连接
        userSessions.remove(userId, session);
        log.info("用户 {} 断开 WebSocket 连接，当前在线 {}", userId, userSessions.size());
    }

    public boolean isOnline(Long userId) {
        WebSocketSession s = userSessions.get(userId);
        return s != null && s.isOpen();
    }

    public WebSocketSession getSession(Long userId) {
        return userSessions.get(userId);
    }

    /** 定向发送给单个用户 */
    public boolean sendToUser(Long userId, Object payload) {
        WebSocketSession session = userSessions.get(userId);
        if (session == null || !session.isOpen()) {
            return false;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
            }
            return true;
        } catch (IOException e) {
            log.warn("发送消息到用户 {} 失败: {}", userId, e.getMessage());
            return false;
        }
    }

    /** 广播给多个用户 */
    public void sendToUsers(Collection<Long> userIds, Object payload) {
        userIds.forEach(uid -> sendToUser(uid, payload));
    }

    /** 当前在线用户ID集合 */
    public Set<Long> onlineUserIds() {
        return Collections.unmodifiableSet(userSessions.keySet());
    }

    public int onlineCount() {
        return userSessions.size();
    }
}