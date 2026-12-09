package com.zhibo.wechat.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 登录失败锁定服务：基于内存原子计数
 * 同一账号连续失败 N 次后锁定 M 分钟
 */
@Slf4j
@Component
public class LoginAttemptService {

    private static class Entry {
        final AtomicInteger failCount = new AtomicInteger(0);
        volatile Instant lockedUntil;
    }

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    private final int maxFailTimes;
    private final long lockMinutes;

    public LoginAttemptService(
            @Value("${wechat.login.max-fail-times}") int maxFailTimes,
            @Value("${wechat.login.lock-minutes}") long lockMinutes) {
        this.maxFailTimes = maxFailTimes;
        this.lockMinutes = lockMinutes;
    }

    private String key(String account) {
        return account == null ? "" : account.toLowerCase();
    }

    /** 是否处于锁定中；若是返回剩余秒数，否则返回 0 */
    public long lockedSecondsRemaining(String account) {
        Entry e = cache.get(key(account));
        if (e == null || e.lockedUntil == null) {
            return 0;
        }
        long remain = Duration.between(Instant.now(), e.lockedUntil).getSeconds();
        if (remain <= 0) {
            e.lockedUntil = null;
            e.failCount.set(0);
            return 0;
        }
        return remain;
    }

    /** 记录一次成功：清零失败计数 */
    public void onSuccess(String account) {
        cache.remove(key(account));
    }

    /** 记录一次失败：返回剩余锁定秒数（0 表示未锁定） */
    public long onFailure(String account) {
        Entry e = cache.computeIfAbsent(key(account), k -> new Entry());
        int fails = e.failCount.incrementAndGet();
        if (fails >= maxFailTimes) {
            e.lockedUntil = Instant.now().plus(Duration.ofMinutes(lockMinutes));
            log.warn("账号 [{}] 连续失败 {} 次，锁定 {} 分钟", key(account), fails, lockMinutes);
            return Duration.ofMinutes(lockMinutes).getSeconds();
        }
        return 0;
    }
}