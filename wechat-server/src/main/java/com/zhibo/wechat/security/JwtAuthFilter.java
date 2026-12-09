package com.zhibo.wechat.security;

import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.common.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * JWT 认证过滤器：除白名单外所有请求必须携带有效 Bearer Token
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Set<String> WHITELIST = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            // 版本更新：版本探针与安装包下载。
            // 安装包由系统下载器发起（无法携带 Authorization 头），故一并开放。
            "/api/v1/app/version",
            "/api/v1/app/download",
            "/ws",
            "/actuator/health"
    );

    /**
     * 公开头像读取路径：/api/v1/media/{fileUuid}/avatar
     * <p>头像需要能被 &lt;img src&gt; 直接渲染（无法携带 Authorization 头），
     * 因此单独开放；该路径仅允许读取 biz_type=4 的头像媒体，
     * 聊天文件 / 云文件 / 动态媒体仍走鉴权下载接口（spec 4.3.4）。</p>
     */
    private static final Pattern PUBLIC_AVATAR_PATTERN =
            Pattern.compile("^/api/v1/media/[^/]+/avatar$");

    private final JwtUtil jwtUtil;
    private final TokenBlacklistService blacklistService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // CORS 预检请求直接放行，由 Spring CorsFilter 处理（不能要求 Authorization 头）
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI();
        return WHITELIST.stream().anyMatch(path::startsWith)
                || PUBLIC_AVATAR_PATTERN.matcher(path).matches();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = extractToken(request);
        if (!StringUtils.hasText(token) || !isCompactJwt(token)) {
            writeError(response, ErrorCode.UNAUTHORIZED);
            return;
        }
        try {
            Claims claims = jwtUtil.parse(token);
            String jti = jwtUtil.getJti(claims);
            if (blacklistService.isRevoked(jti)) {
                writeError(response, ErrorCode.TOKEN_REVOKED);
                return;
            }
            Long userId = jwtUtil.getUserId(claims);
            UserContext.set(userId, jti);
            chain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            writeError(response, ErrorCode.TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("JWT 解析失败: {}", e.getMessage());
            writeError(response, ErrorCode.UNAUTHORIZED);
        } finally {
            UserContext.clear();
        }
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }

    /** JWT compact 形式必须是 header.payload.signature（恰好两个点） */
    private static boolean isCompactJwt(String token) {
        int first = token.indexOf('.');
        if (first <= 0) {
            return false;
        }
        int second = token.indexOf('.', first + 1);
        return second > first + 1 && token.indexOf('.', second + 1) < 0 && second < token.length() - 1;
    }

    private void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(200);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        Result<Object> body = Result.fail(errorCode);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}