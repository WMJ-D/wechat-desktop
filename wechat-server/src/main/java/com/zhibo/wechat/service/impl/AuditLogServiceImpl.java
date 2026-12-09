package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.entity.AuditLog;
import com.zhibo.wechat.mapper.AuditLogMapper;
import com.zhibo.wechat.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 审计日志服务实现（异步落库，不阻塞业务）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    private final AuditLogMapper auditLogMapper;

    @Value("${wechat.audit.retention-days:180}")
    private int retentionDays;

    @Async
    @Override
    public void record(Long operatorId, String module, String action, String target,
                        boolean success, Integer errorCode, String detail) {
        try {
            AuditLog log_ = new AuditLog();
            log_.setOperatorId(operatorId);
            log_.setModule(module);
            log_.setAction(action);
            log_.setTarget(target);
            log_.setResult(success ? 1 : 0);
            log_.setErrorCode(errorCode);
            log_.setTraceId(MDC.get("traceId"));
            log_.setDetail(detail != null && detail.length() > 1000
                    ? detail.substring(0, 1000) : detail);
            auditLogMapper.insert(log_);
        } catch (Exception e) {
            AuditLogServiceImpl.log.warn("审计日志写入失败", e);
        }
    }

    @Override
    public int cleanExpired() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(retentionDays);
        return auditLogMapper.delete(new LambdaQueryWrapper<AuditLog>()
                .lt(AuditLog::getCreateTime, threshold));
    }
}