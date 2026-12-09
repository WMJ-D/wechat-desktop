package com.zhibo.wechat.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.entity.TokenBlacklist;
import com.zhibo.wechat.mapper.TokenBlacklistMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * 令牌黑名单：用于退出登录立即失效
 */
@Service
@RequiredArgsConstructor
public class TokenBlacklistService {

    private final TokenBlacklistMapper blacklistMapper;

    /** 将令牌 jti 加入黑名单 */
    public void revoke(String jti, Long userId, Date expireTime) {
        TokenBlacklist entity = new TokenBlacklist();
        entity.setTokenId(jti);
        entity.setUserId(userId);
        entity.setExpireTime(LocalDateTime.ofInstant(
                expireTime.toInstant(), ZoneId.systemDefault()));
        try {
            blacklistMapper.insert(entity);
        } catch (Exception ignored) {
            // 唯一约束冲突说明已在黑名单
        }
    }

    /** 判断 jti 是否在黑名单 */
    public boolean isRevoked(String jti) {
        Long count = blacklistMapper.selectCount(
                new LambdaQueryWrapper<TokenBlacklist>().eq(TokenBlacklist::getTokenId, jti));
        return count != null && count > 0;
    }

    /** 清理已过期记录（定时任务调用） */
    public int cleanExpired() {
        return blacklistMapper.delete(
                new LambdaQueryWrapper<TokenBlacklist>()
                        .lt(TokenBlacklist::getExpireTime, LocalDateTime.now()));
    }
}