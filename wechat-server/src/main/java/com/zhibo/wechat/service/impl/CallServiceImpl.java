package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.message.MessageVO;
import com.zhibo.wechat.entity.CallRecord;
import com.zhibo.wechat.entity.Conversation;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.OfflineMessage;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.CallRecordMapper;
import com.zhibo.wechat.mapper.ConversationMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.OfflineMessageMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.service.CallService;
import com.zhibo.wechat.service.FriendService;
import com.zhibo.wechat.websocket.WebSocketSessionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 通话服务实现：信令路由 + 状态机 + 超时控制
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CallServiceImpl implements CallService {

    private final CallRecordMapper callRecordMapper;
    private final FriendService friendService;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final ConversationMapper conversationMapper;
    private final OfflineMessageMapper offlineMessageMapper;
    private final WebSocketSessionManager sessionManager;

    @Value("${wechat.call.ring-timeout-seconds:60}")
    private int ringTimeoutSeconds;

    @Value("${wechat.offline-message.retention-days:30}")
    private int offlineRetentionDays;

    /** callId → 通话上下文 */
    private final Map<String, CallContext> activeCalls = new ConcurrentHashMap<>();

    /** userId → callId（每人同时仅一通通话） */
    private final Map<Long, String> userCallLock = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

    private static class CallContext {
        String callId;
        Long callerId;
        Long calleeId;
        int callType;
        String state; // RINGING / IN_CALL / ENDED
        LocalDateTime startTime;
        ScheduledFuture<?> timeoutFuture;
    }

    @Override
    public void handleSignal(Long userId, String action, String callId, Long targetUserId,
                              Integer callType, Object data) {
        switch (action) {
            case "INVITE" -> onInvite(userId, callId, targetUserId, callType);
            case "ACCEPT" -> onAccept(userId, callId);
            case "REJECT" -> onReject(userId, callId);
            case "CANCEL" -> onCancel(userId, callId);
            case "HANGUP" -> onHangup(userId, callId);
            case "NETWORK_END" -> onNetworkEnd(userId, callId);
            case "SDP_OFFER", "SDP_ANSWER", "ICE_CANDIDATE" -> forwardSignal(userId, callId, action, data);
            case "MUTE", "UNMUTE", "CAMERA_ON", "CAMERA_OFF" -> forwardSignal(userId, callId, action, data);
            default -> log.warn("未知信令 action={}", action);
        }
    }

    private void onInvite(Long callerId, String callId, Long calleeId, Integer callType) {
        int type = callType == null ? CallRecord.TYPE_VOICE : callType;
        // 1. 校验好友
        if (!friendService.isFriend(callerId, calleeId)) {
            sendSignal(callerId, "ERROR", callId, Map.of("error", ErrorCode.CALL_NOT_FRIEND.getMessage()));
            return;
        }
        // 2. 校验被叫在线
        if (!sessionManager.isOnline(calleeId)) {
            sendSignal(callerId, "OFFLINE", callId, Map.of());
            finishCall(newContext(callId, callerId, calleeId, type), CallRecord.RESULT_NO_ANSWER);
            return;
        }
        // 3. 忙线校验（原子占用）
        if (userCallLock.putIfAbsent(callerId, callId) != null) {
            sendSignal(callerId, "ERROR", callId, Map.of("error", ErrorCode.CALL_ALREADY_IN_CALL.getMessage()));
            return;
        }
        if (userCallLock.putIfAbsent(calleeId, callId) != null) {
            userCallLock.remove(callerId, callId);
            sendSignal(callerId, "BUSY", callId, Map.of());
            finishCall(newContext(callId, callerId, calleeId, type), CallRecord.RESULT_BUSY);
            return;
        }
        // 4. 建立通话上下文
        CallContext ctx = newContext(callId, callerId, calleeId, type);
        ctx.state = "RINGING";
        activeCalls.put(callId, ctx);
        // 5. 启动 60s 超时
        ctx.timeoutFuture = scheduler.schedule(() -> onTimeout(callId), ringTimeoutSeconds, TimeUnit.SECONDS);

        // 6. 转发 INVITE 给被叫
        User caller = userMapper.selectById(callerId);
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", "INVITE");
        payload.put("callId", callId);
        payload.put("callerId", callerId);
        payload.put("callerNickname", caller.getNickname());
        payload.put("callType", type == CallRecord.TYPE_VIDEO ? "VIDEO" : "VOICE");
        sendEnvelope(calleeId, "CALL_SIGNAL", payload);
    }

    private void onAccept(Long calleeId, String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null || !Objects.equals(ctx.calleeId, calleeId) || !"RINGING".equals(ctx.state)) {
            return;
        }
        ctx.state = "IN_CALL";
        ctx.startTime = LocalDateTime.now();
        if (ctx.timeoutFuture != null) {
            ctx.timeoutFuture.cancel(false);
        }
        forwardSignal(calleeId, callId, "ACCEPT", null);
    }

    private void onReject(Long calleeId, String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null || !Objects.equals(ctx.calleeId, calleeId)) return;
        forwardSignal(calleeId, callId, "REJECT", null);
        finishCall(ctx, CallRecord.RESULT_REJECTED);
    }

    private void onCancel(Long callerId, String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null || !Objects.equals(ctx.callerId, callerId)) return;
        forwardSignal(callerId, callId, "CANCEL", null);
        finishCall(ctx, CallRecord.RESULT_CANCELED);
    }

    private void onHangup(Long userId, String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null) return;
        forwardSignal(userId, callId, "HANGUP", null);
        // 按通话实际状态落库：已接通 / 主叫取消 / 被叫拒绝
        finishCall(ctx, resolveHangupResult(ctx, userId));
    }

    /**
     * 网络异常结束（spec 5.8.8）：结束通话、转发对端、按「异常结束」落库
     */
    private void onNetworkEnd(Long userId, String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null) return;
        if (!Objects.equals(ctx.callerId, userId) && !Objects.equals(ctx.calleeId, userId)) return;
        forwardSignal(userId, callId, "NETWORK_END", null);
        finishCall(ctx, CallRecord.RESULT_NETWORK_ERROR);
    }

    private void onTimeout(String callId) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null || !"RINGING".equals(ctx.state)) return;
        Map<String, Object> payload = Map.of("action", "TIMEOUT", "callId", callId);
        sendEnvelope(ctx.callerId, "CALL_SIGNAL", payload);
        sendEnvelope(ctx.calleeId, "CALL_SIGNAL", payload);
        finishCall(ctx, CallRecord.RESULT_NO_ANSWER);
    }

    private void forwardSignal(Long fromUid, String callId, String action, Object data) {
        CallContext ctx = activeCalls.get(callId);
        if (ctx == null) return;
        Long peerUid = Objects.equals(ctx.callerId, fromUid) ? ctx.calleeId : ctx.callerId;
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", action);
        payload.put("callId", callId);
        if (data != null) payload.put("data", data);
        sendEnvelope(peerUid, "CALL_SIGNAL", payload);
    }

    private void sendSignal(Long uid, String action, String callId, Map<String, Object> extra) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("action", action);
        payload.put("callId", callId);
        payload.putAll(extra);
        sendEnvelope(uid, "CALL_SIGNAL", payload);
    }

    private void sendEnvelope(Long uid, String type, Map<String, Object> payload) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", type);
        envelope.put("payload", payload);
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());
        sessionManager.sendToUser(uid, envelope);
    }

    private CallContext newContext(String callId, Long callerId, Long calleeId, int callType) {
        CallContext ctx = new CallContext();
        ctx.callId = callId;
        ctx.callerId = callerId;
        ctx.calleeId = calleeId;
        ctx.callType = callType;
        ctx.state = "RINGING";
        return ctx;
    }

    /**
     * 通话结束统一收口：落库通话记录 + 写入双方单聊通话消息（spec 5.8.7）
     */
    private void finishCall(CallContext ctx, int result) {
        LocalDateTime endTime = LocalDateTime.now();
        int duration = 0;
        if (ctx.startTime != null) {
            duration = (int) Duration.between(ctx.startTime, endTime).getSeconds();
            if (duration < 0) {
                duration = 0;
            }
        }
        saveCallRecord(ctx.callId, ctx.callerId, ctx.calleeId, ctx.callType,
                result, duration, ctx.startTime, endTime);
        saveCallMessage(ctx, result, duration);
        cleanup(ctx.callId);
    }

    /**
     * 按通话实际状态判定挂断结果（spec 5.8.3）：
     * 已接通 → 已接通；未接通时主叫挂断 → 已取消，被叫挂断 → 已拒绝
     */
    private int resolveHangupResult(CallContext ctx, Long userId) {
        if ("IN_CALL".equals(ctx.state)) {
            return CallRecord.RESULT_ANSWERED;
        }
        if (Objects.equals(ctx.callerId, userId)) {
            return CallRecord.RESULT_CANCELED;
        }
        if (Objects.equals(ctx.calleeId, userId)) {
            return CallRecord.RESULT_REJECTED;
        }
        return CallRecord.RESULT_NO_ANSWER;
    }

    private void saveCallRecord(String callId, Long callerId, Long calleeId,
                                  int callType, int result, int duration,
                                  LocalDateTime start, LocalDateTime end) {
        try {
            CallRecord r = new CallRecord();
            r.setCallId(callId);
            r.setCallerId(callerId);
            r.setCalleeId(calleeId);
            r.setCallType(callType);
            r.setCallResult(result);
            r.setDurationSeconds(duration);
            r.setStartTime(start);
            r.setEndTime(end);
            callRecordMapper.insert(r);
        } catch (Exception e) {
            log.warn("保存通话记录失败 callId={}", callId, e);
        }
    }

    /**
     * 通话结束后在双方单聊会话中写入 CALL 消息（spec 5.8.7）：
     * 内容包含呼叫类型与结果，已接通时包含实际通话时长；
     * 消息发送方为主叫，发起方向由 senderId 体现。
     */
    private void saveCallMessage(CallContext ctx, int result, int duration) {
        try {
            // conversation_id 记录发送方（主叫）一侧的会话行
            Long conversationId = ensurePrivateConversation(ctx.callerId, ctx.calleeId);
            Long peerConversationId = ensurePrivateConversation(ctx.calleeId, ctx.callerId);

            LocalDateTime now = LocalDateTime.now();
            Message msg = new Message();
            msg.setClientMsgId(UUID.randomUUID().toString());
            msg.setConversationType(Conversation.TYPE_PRIVATE);
            msg.setConversationId(conversationId);
            msg.setSenderId(ctx.callerId);
            msg.setReceiverId(ctx.calleeId);
            msg.setMsgType(Message.TYPE_CALL);
            msg.setContent(buildCallContent(ctx.callType, result, duration));
            msg.setStatus(Message.STATUS_SENT);
            msg.setSendTime(now);
            messageMapper.insert(msg);

            updateConversationLastMsg(conversationId, msg);
            updateConversationLastMsg(peerConversationId, msg);

            User caller = userMapper.selectById(ctx.callerId);
            MessageVO vo = MessageVO.builder()
                    .serverMsgId(msg.getId())
                    .clientMsgId(msg.getClientMsgId())
                    .conversationType("PRIVATE")
                    .targetId(ctx.calleeId)
                    .senderId(ctx.callerId)
                    .senderNickname(caller == null ? "" : caller.getNickname())
                    .senderAvatar(caller == null ? null : caller.getAvatar())
                    .msgType("CALL")
                    .content(msg.getContent())
                    .sendTime(toMillis(now))
                    .build();
            deliverCallMessage(ctx.calleeId, msg.getId(), vo);
            deliverCallMessage(ctx.callerId, msg.getId(), vo);
        } catch (Exception e) {
            log.warn("写入通话消息失败 callId={}", ctx.callId, e);
        }
    }

    /** 单聊会话行：不存在则创建（双方各一行） */
    private Long ensurePrivateConversation(Long ownerId, Long friendId) {
        Conversation c = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getOwnerId, ownerId)
                .eq(Conversation::getConversationType, Conversation.TYPE_PRIVATE)
                .eq(Conversation::getTargetId, friendId).last("LIMIT 1"));
        if (c != null) {
            return c.getId();
        }
        Conversation nc = new Conversation();
        nc.setOwnerId(ownerId);
        nc.setConversationType(Conversation.TYPE_PRIVATE);
        nc.setTargetId(friendId);
        try {
            conversationMapper.insert(nc);
            return nc.getId();
        } catch (DuplicateKeyException e) {
            Conversation dup = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                    .eq(Conversation::getOwnerId, ownerId)
                    .eq(Conversation::getConversationType, Conversation.TYPE_PRIVATE)
                    .eq(Conversation::getTargetId, friendId).last("LIMIT 1"));
            return dup == null ? null : dup.getId();
        }
    }

    /** 更新会话最后一条消息摘要 */
    private void updateConversationLastMsg(Long conversationId, Message msg) {
        if (conversationId == null) {
            return;
        }
        Conversation c = conversationMapper.selectById(conversationId);
        if (c != null) {
            c.setLastMsgId(msg.getId());
            c.setLastMsgTime(msg.getSendTime());
            conversationMapper.updateById(c);
        }
    }

    /** 推送通话消息：在线直投，离线写离线表 */
    private void deliverCallMessage(Long uid, Long messageId, MessageVO vo) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "CHAT_MESSAGE");
        envelope.put("payload", vo);
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());
        if (sessionManager.sendToUser(uid, envelope)) {
            return;
        }
        try {
            OfflineMessage om = new OfflineMessage();
            om.setMessageId(messageId);
            om.setReceiverId(uid);
            om.setExpireTime(LocalDateTime.now().plusDays(offlineRetentionDays));
            offlineMessageMapper.insert(om);
        } catch (DuplicateKeyException ignored) {
            // 已存在离线记录
        } catch (Exception e) {
            log.warn("写入通话消息离线记录失败 uid={}, err={}", uid, e.getMessage());
        }
    }

    /** 通话消息内容：呼叫类型 · 结果 · 通话时长 */
    private String buildCallContent(int callType, int result, int duration) {
        StringBuilder sb = new StringBuilder(callTypeText(callType));
        sb.append(" · ").append(callResultText(result));
        if (duration > 0) {
            sb.append(" · ").append(formatDuration(duration));
        }
        return sb.toString();
    }

    /** 呼叫类型文案（与前端 CALL_TYPE_TEXT 一致） */
    private String callTypeText(int callType) {
        return callType == CallRecord.TYPE_VIDEO ? "视频通话" : "语音通话";
    }

    /** 通话结果文案（与前端 CALL_RESULT_TEXT 一致） */
    private String callResultText(int result) {
        return switch (result) {
            case CallRecord.RESULT_ANSWERED -> "已接通";
            case CallRecord.RESULT_REJECTED -> "已拒绝";
            case CallRecord.RESULT_CANCELED -> "已取消";
            case CallRecord.RESULT_NO_ANSWER -> "未接听";
            case CallRecord.RESULT_BUSY -> "忙线";
            case CallRecord.RESULT_NETWORK_ERROR -> "异常结束";
            default -> "通话结束";
        };
    }

    /** 时长格式化（秒 → mm:ss / h:mm:ss） */
    private String formatDuration(int seconds) {
        int total = Math.max(0, seconds);
        int h = total / 3600;
        int m = (total % 3600) / 60;
        int s = total % 60;
        if (h > 0) {
            return String.format("%d:%02d:%02d", h, m, s);
        }
        return String.format("%02d:%02d", m, s);
    }

    private Long toMillis(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void cleanup(String callId) {
        CallContext ctx = activeCalls.remove(callId);
        if (ctx != null) {
            userCallLock.remove(ctx.callerId, callId);
            userCallLock.remove(ctx.calleeId, callId);
            if (ctx.timeoutFuture != null) ctx.timeoutFuture.cancel(false);
        }
    }

    @Override
    public List<CallRecord> listMyRecords() {
        Long uid = com.zhibo.wechat.security.UserContext.requireUserId();
        return callRecordMapper.selectList(new LambdaQueryWrapper<CallRecord>()
                .and(w -> w.eq(CallRecord::getCallerId, uid).or().eq(CallRecord::getCalleeId, uid))
                .orderByDesc(CallRecord::getId).last("LIMIT 100"));
    }
}
