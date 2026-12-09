package com.zhibo.wechat.service;

import com.zhibo.wechat.entity.CallRecord;

import java.util.List;

/**
 * 通话服务
 */
public interface CallService {

    /** 处理信令 */
    void handleSignal(Long userId, String action, String callId, Long targetUserId,
                      Integer callType, Object data);

    /** 通话记录 */
    List<CallRecord> listMyRecords();
}