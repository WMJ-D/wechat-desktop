package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.auth.LoginRequest;
import com.zhibo.wechat.dto.auth.LoginResponse;
import com.zhibo.wechat.dto.auth.RegisterRequest;
import com.zhibo.wechat.entity.FriendGroup;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.FriendGroupMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.JwtUtil;
import com.zhibo.wechat.security.LoginAttemptService;
import com.zhibo.wechat.security.TokenBlacklistService;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.AuthService;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 认证服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final FriendGroupMapper friendGroupMapper;
    private final JwtUtil jwtUtil;
    private final LoginAttemptService loginAttemptService;
    private final TokenBlacklistService blacklistService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Value("${wechat.websocket.path:/ws}")
    private String wsPath;

    @Value("${server.port:8080}")
    private int serverPort;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long register(RegisterRequest req) {
        // 1. 两次密码一致性
        if (!req.getPassword().equals(req.getConfirmPassword())) {
            throw new BizException(ErrorCode.PASSWORD_NOT_MATCH);
        }
        // 2. 密码复杂度：必须同时包含字母和数字
        if (!req.getPassword().matches("^(?=.*[a-zA-Z])(?=.*\\d).{8,32}$")) {
            throw new BizException(ErrorCode.PASSWORD_TOO_WEAK);
        }
        // 3. 账号占用检查（数据库唯一约束兜底，忽略大小写由 collation 保证）
        Long exists = userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getAccount, req.getAccount()));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.ACCOUNT_OCCUPIED);
        }

        // 4. 创建用户
        User user = new User();
        user.setAccount(req.getAccount());
        user.setNickname(req.getNickname());
        user.setPasswordHash(passwordEncoder.encode(req.getPassword()));
        user.setStatus(1);
        user.setCloudUsedBytes(0L);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.ACCOUNT_OCCUPIED);
        }

        // 5. 创建默认分组（同事务）
        FriendGroup defaultGroup = new FriendGroup();
        defaultGroup.setUserId(user.getId());
        defaultGroup.setName(FriendGroup.DEFAULT_NAME);
        defaultGroup.setGroupType(FriendGroup.TYPE_DEFAULT);
        defaultGroup.setSort(0);
        friendGroupMapper.insert(defaultGroup);

        log.info("用户注册成功 userId={}, account={}", user.getId(), req.getAccount());
        return user.getId();
    }

    @Override
    public LoginResponse login(LoginRequest req) {
        String account = req.getAccount();
        // 1. 锁定检查
        long lockedSec = loginAttemptService.lockedSecondsRemaining(account);
        if (lockedSec > 0) {
            throw new BizException(ErrorCode.LOGIN_LOCKED,
                    String.format("登录尝试过多，请 %d 秒后再试", lockedSec));
        }

        // 2. 查询用户
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getAccount, account));
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            loginAttemptService.onFailure(account);
            throw new BizException(ErrorCode.ACCOUNT_OR_PASSWORD_WRONG);
        }

        // 3. 用户级锁定（DB 字段）
        if (user.getLockUntil() != null && user.getLockUntil().isAfter(LocalDateTime.now())) {
            long remain = java.time.Duration.between(LocalDateTime.now(), user.getLockUntil())
                    .getSeconds();
            throw new BizException(ErrorCode.LOGIN_LOCKED,
                    String.format("账号已锁定，请 %d 秒后再试", remain));
        }

        // 4. 密码校验
        if (!passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            long lockSec = loginAttemptService.onFailure(account);
            if (lockSec > 0) {
                throw new BizException(ErrorCode.LOGIN_LOCKED,
                        String.format("登录尝试过多，账号已锁定 %d 秒", lockSec));
            }
            throw new BizException(ErrorCode.ACCOUNT_OR_PASSWORD_WRONG);
        }

        // 5. 登录成功
        loginAttemptService.onSuccess(account);
        String token = jwtUtil.generate(user.getId());
        String wsUrl = String.format("ws://localhost:%d%s", serverPort, wsPath);

        return LoginResponse.builder()
                .token(token)
                .userId(user.getId())
                .account(user.getAccount())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .wsUrl(wsUrl)
                .build();
    }

    @Override
    public void logout() {
        Long userId = UserContext.getUserId();
        String jti = UserContext.getJti();
        if (userId == null || jti == null) {
            return;
        }
        // 用当前请求 token 重新解析过期时间
        // 简化：直接设置 72h 后的过期时间（与 JWT 配置一致）
        LocalDateTime expire = LocalDateTime.now().plusHours(72);
        blacklistService.revoke(jti, userId,
                java.util.Date.from(expire.atZone(java.time.ZoneId.systemDefault()).toInstant()));
        log.info("用户退出登录 userId={}", userId);
    }
}