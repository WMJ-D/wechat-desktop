package com.zhibo.wechat.websocket;

import com.zhibo.wechat.security.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WebSocket 握手拦截器：从 URL 参数 token 中解析并校验 JWT
 * <p>注意：生产环境应通过子协议或 Cookie 传递 token，避免 URL 日志泄露</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "WS_USER_ID";
    public static final String ATTR_TOKEN_JTI = "WS_TOKEN_JTI";

    private final JwtUtil jwtUtil;

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            return false;
        }
        HttpServletRequest req = servletRequest.getServletRequest();
        String token = req.getParameter("token");
        if (!StringUtils.hasText(token) || token.indexOf('.') < 0) {
            log.warn("WebSocket 握手缺少有效 token");
            return false;
        }
        try {
            Claims claims = jwtUtil.parse(token);
            Long userId = jwtUtil.getUserId(claims);
            attributes.put(ATTR_USER_ID, userId);
            attributes.put(ATTR_TOKEN_JTI, jwtUtil.getJti(claims));
            return true;
        } catch (Exception e) {
            log.warn("WebSocket 握手 JWT 校验失败: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Exception exception) {
        // 无需处理
    }
}