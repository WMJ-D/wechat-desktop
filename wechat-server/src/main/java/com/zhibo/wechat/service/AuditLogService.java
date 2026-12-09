package com.zhibo.wechat.service;

/**
 * 审计日志服务
 */
public interface AuditLogService {

    /** 记录审计事件 */
    void record(Long operatorId, String module, String action, String target,
                boolean success, Integer errorCode, String detail);

    /** 清理过期日志 */
    int cleanExpired();
}