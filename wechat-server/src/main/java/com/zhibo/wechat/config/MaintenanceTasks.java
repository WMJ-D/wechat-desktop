package com.zhibo.wechat.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.entity.OfflineMessage;
import com.zhibo.wechat.mapper.OfflineMessageMapper;
import com.zhibo.wechat.security.TokenBlacklistService;
import com.zhibo.wechat.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 定时维护任务
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MaintenanceTasks {

    private final OfflineMessageMapper offlineMessageMapper;
    private final TokenBlacklistService tokenBlacklistService;
    private final AuditLogService auditLogService;

    /** 每天凌晨 3 点清理过期数据 */
    @Scheduled(cron = "${wechat.maintenance.clean-cron:0 0 3 * * ?}")
    public void dailyClean() {
        log.info("开始执行定时清理任务");
        // 1. 清理过期离线消息
        int offlineDeleted = offlineMessageMapper.delete(
                new LambdaQueryWrapper<OfflineMessage>()
                        .lt(OfflineMessage::getExpireTime, LocalDateTime.now()));
        log.info("清理过期离线消息: {} 条", offlineDeleted);

        // 2. 清理过期 JWT 黑名单
        int tokenDeleted = tokenBlacklistService.cleanExpired();
        log.info("清理过期 JWT 黑名单: {} 条", tokenDeleted);

        // 3. 清理过期审计日志
        int auditDeleted = auditLogService.cleanExpired();
        log.info("清理过期审计日志: {} 条", auditDeleted);
    }
}