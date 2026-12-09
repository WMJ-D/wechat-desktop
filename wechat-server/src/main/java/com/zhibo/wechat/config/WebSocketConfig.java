package com.zhibo.wechat.config;

import com.zhibo.wechat.websocket.IMWebSocketHandler;
import com.zhibo.wechat.websocket.WebSocketAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * WebSocket 配置
 */
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final IMWebSocketHandler imWebSocketHandler;
    private final WebSocketAuthInterceptor authInterceptor;

    @Value("${wechat.websocket.path:/ws}")
    private String wsPath;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(imWebSocketHandler, wsPath)
                .addInterceptors(authInterceptor)
                .setAllowedOrigins("*");
    }
}