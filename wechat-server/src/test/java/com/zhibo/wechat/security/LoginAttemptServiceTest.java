package com.zhibo.wechat.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 登录失败锁定服务测试
 */
class LoginAttemptServiceTest {

    private LoginAttemptService service;

    @BeforeEach
    void setup() {
        service = new LoginAttemptService(5, 5); // 5次失败锁5分钟
    }

    @Test
    @DisplayName("前 4 次失败不锁定，第 5 次失败立即锁定")
    void lockAfter5Failures() {
        String account = "alice";
        for (int i = 1; i <= 4; i++) {
            long remain = service.onFailure(account);
            assertThat(remain).isEqualTo(0);
            assertThat(service.lockedSecondsRemaining(account)).isEqualTo(0);
        }
        // 第 5 次
        long remain = service.onFailure(account);
        assertThat(remain).isGreaterThan(0);
        assertThat(service.lockedSecondsRemaining(account)).isGreaterThan(0);
    }

    @Test
    @DisplayName("登录成功清零失败计数")
    void successResetsCounter() {
        String account = "alice";
        for (int i = 0; i < 4; i++) {
            service.onFailure(account);
        }
        service.onSuccess(account);
        // 重新计数：再次失败 1 次不应锁定
        long remain = service.onFailure(account);
        assertThat(remain).isEqualTo(0);
    }

    @Test
    @DisplayName("账号大小写视为同一账号")
    void accountCaseInsensitive() {
        for (int i = 0; i < 3; i++) {
            service.onFailure("Alice");
        }
        for (int i = 0; i < 2; i++) {
            service.onFailure("ALICE");
        }
        // 累计 5 次，应锁定
        assertThat(service.lockedSecondsRemaining("alice")).isGreaterThan(0);
    }
}