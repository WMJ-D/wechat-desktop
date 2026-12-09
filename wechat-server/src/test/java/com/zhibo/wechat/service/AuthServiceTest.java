package com.zhibo.wechat.service;

import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.auth.LoginRequest;
import com.zhibo.wechat.dto.auth.LoginResponse;
import com.zhibo.wechat.dto.auth.RegisterRequest;
import com.zhibo.wechat.mapper.FriendGroupMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.JwtUtil;
import com.zhibo.wechat.security.LoginAttemptService;
import com.zhibo.wechat.security.TokenBlacklistService;
import com.zhibo.wechat.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 认证服务单元测试
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private FriendGroupMapper friendGroupMapper;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private LoginAttemptService loginAttemptService;
    @Mock
    private TokenBlacklistService blacklistService;

    @InjectMocks
    private AuthServiceImpl authService;

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(authService, "wsPath", "/ws");
        ReflectionTestUtils.setField(authService, "serverPort", 8080);
    }

    @Test
    @DisplayName("注册：两次密码不一致应抛 1002")
    void register_passwordNotMatch() {
        RegisterRequest req = new RegisterRequest();
        req.setAccount("alice_01");
        req.setNickname("Alice");
        req.setPassword("abc12345");
        req.setConfirmPassword("abc99999");

        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", ErrorCode.PASSWORD_NOT_MATCH.getCode());
    }

    @Test
    @DisplayName("注册：密码纯字母应抛 1003")
    void register_passwordNoDigit() {
        RegisterRequest req = new RegisterRequest();
        req.setAccount("alice_01");
        req.setNickname("Alice");
        req.setPassword("abcdefgh");
        req.setConfirmPassword("abcdefgh");

        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", ErrorCode.PASSWORD_TOO_WEAK.getCode());
    }

    @Test
    @DisplayName("注册：账号已存在应抛 1001")
    void register_accountOccupied() {
        RegisterRequest req = new RegisterRequest();
        req.setAccount("alice_01");
        req.setNickname("Alice");
        req.setPassword("abc12345");
        req.setConfirmPassword("abc12345");
        when(userMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", ErrorCode.ACCOUNT_OCCUPIED.getCode());
    }

    @Test
    @DisplayName("登录：账号被锁定应抛 1005")
    void login_locked() {
        LoginRequest req = new LoginRequest();
        req.setAccount("alice_01");
        req.setPassword("abc12345");
        when(loginAttemptService.lockedSecondsRemaining("alice_01")).thenReturn(120L);

        assertThatThrownBy(() -> authService.login(req))
                .isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", ErrorCode.LOGIN_LOCKED.getCode());
    }

    @Test
    @DisplayName("登录：用户不存在应抛 1004（不暴露账号是否存在）")
    void login_userNotFound() {
        LoginRequest req = new LoginRequest();
        req.setAccount("ghost");
        req.setPassword("abc12345");
        when(loginAttemptService.lockedSecondsRemaining("ghost")).thenReturn(0L);
        when(userMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> authService.login(req))
                .isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", ErrorCode.ACCOUNT_OR_PASSWORD_WRONG.getCode());
    }

    @Test
    @DisplayName("登录：成功签发 token 和 wsUrl")
    void login_success() {
        com.zhibo.wechat.entity.User u = new com.zhibo.wechat.entity.User();
        u.setId(1L);
        u.setAccount("alice_01");
        u.setNickname("Alice");
        u.setStatus(1);
        u.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode("abc12345"));

        when(loginAttemptService.lockedSecondsRemaining("alice_01")).thenReturn(0L);
        when(userMapper.selectOne(any())).thenReturn(u);
        when(jwtUtil.generate(1L)).thenReturn("mock.jwt.token");

        LoginResponse resp = authService.login(new LoginRequest() {{
            setAccount("alice_01");
            setPassword("abc12345");
        }});

        assertThat(resp.getToken()).isEqualTo("mock.jwt.token");
        assertThat(resp.getUserId()).isEqualTo(1L);
        assertThat(resp.getWsUrl()).contains("/ws");
    }
}