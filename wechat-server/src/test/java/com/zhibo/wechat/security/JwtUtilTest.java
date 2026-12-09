package com.zhibo.wechat.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 工具测试
 */
class JwtUtilTest {

    private static final String VALID_SECRET =
            "test-secret-key-for-unit-test-0123456789abcdef-EXTRA-PADDING-TO-64-BYTES";

    private JwtUtil jwtUtil;

    @BeforeEach
    void setup() {
        jwtUtil = new JwtUtil(VALID_SECRET, 1, "wechat-im-test");
    }

    @Test
    @DisplayName("签发与解析：用户ID 与 jti 正确")
    void signAndParse() {
        String token = jwtUtil.generate(123L);
        assertThat(token).isNotBlank();

        Claims claims = jwtUtil.parse(token);
        assertThat(jwtUtil.getUserId(claims)).isEqualTo(123L);
        assertThat(jwtUtil.getJti(claims)).isNotBlank();
    }

    @Test
    @DisplayName("错误密钥应拒绝")
    void wrongSecretRejected() {
        JwtUtil other = new JwtUtil(
                "another-secret-key-totally-different-0123456789abcdef-EXTRA-PADDING-TO-64-BYTES",
                1, "wechat-im-test");
        String token = other.generate(1L);
        assertThatThrownBy(() -> jwtUtil.parse(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("过期令牌应抛 ExpiredJwtException")
    void expiredTokenRejected() throws InterruptedException {
        JwtUtil shortLived = new JwtUtil(VALID_SECRET, 0, "wechat-im-test");
        String token = shortLived.generate(1L);
        Thread.sleep(100);
        assertThatThrownBy(() -> jwtUtil.parse(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("短密钥应在构造时拒绝")
    void shortSecretRejected() {
        assertThatThrownBy(() -> new JwtUtil("short", 1, "test"))
                .isInstanceOf(IllegalStateException.class);
    }
}