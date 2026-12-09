package com.zhibo.wechat.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 工具：HS512 签发与解析，含 jti 用于黑名单注销
 */
@Slf4j
@Component
public class JwtUtil {

    private final SecretKey secretKey;
    private final long expireMillis;
    private final String issuer;

    public JwtUtil(
            @Value("${wechat.jwt.secret}") String secret,
            @Value("${wechat.jwt.expire-hours}") long expireHours,
            @Value("${wechat.jwt.issuer}") String issuer) {
        if (secret == null) {
            throw new IllegalStateException("JWT 密钥未配置，请配置 WECHAT_JWT_SECRET");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        // HS512 算法要求密钥 ≥ 64 字节（512 bits）
        if (keyBytes.length < 64) {
            throw new IllegalStateException(
                    "JWT 密钥长度不足，HS512 要求 ≥ 64 字节（当前 " + keyBytes.length + " 字节）");
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expireMillis = Duration.ofHours(expireHours).toMillis();
        this.issuer = issuer;
    }

    /** 签发 JWT，sub=userId，jti=UUID */
    public String generate(Long userId) {
        Date now = new Date();
        Date expire = new Date(now.getTime() + expireMillis);
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .issuer(issuer)
                .issuedAt(now)
                .expiration(expire)
                .signWith(secretKey, Jwts.SIG.HS512)
                .compact();
    }

    /** 解析 JWT；失败抛异常 */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /** 获取用户ID */
    public Long getUserId(Claims claims) {
        return Long.valueOf(claims.getSubject());
    }

    /** 获取 jti */
    public String getJti(Claims claims) {
        return claims.getId();
    }

    /** 获取过期时间 */
    public Date getExpiration(Claims claims) {
        return claims.getExpiration();
    }
}