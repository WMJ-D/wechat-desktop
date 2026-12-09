package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.message.ChatMessageRequest;
import com.zhibo.wechat.dto.message.MessageVO;
import com.zhibo.wechat.entity.Conversation;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.OfflineMessage;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.MediaAssetMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.OfflineMessageMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.service.ChatGroupService;
import com.zhibo.wechat.service.ConversationService;
import com.zhibo.wechat.service.FriendService;
import com.zhibo.wechat.service.MessageService;
import com.zhibo.wechat.websocket.WebSocketSessionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 消息服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MessageServiceImpl implements MessageService {

    private final MessageMapper messageMapper;
    private final OfflineMessageMapper offlineMessageMapper;
    private final MediaAssetMapper mediaAssetMapper;
    private final UserMapper userMapper;
    private final FriendService friendService;
    private final ChatGroupService chatGroupService;
    private final ConversationService conversationService;
    private final WebSocketSessionManager sessionManager;
    private final ObjectMapper objectMapper;

    /** 撤回时间窗口（分钟）：超过则不允许撤回 */
    private static final long RECALL_WINDOW_MINUTES = 2;

    @Value("${wechat.offline-message.retention-days:30}")
    private int offlineRetentionDays;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleChatMessage(Long senderId, ChatMessageRequest req) {
        // 1. 基础校验
        validateMessage(req);

        // 2. 幂等去重：按 clientMsgId
        Message existing = messageMapper.selectOne(
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getClientMsgId, req.getClientMsgId()).last("LIMIT 1"));
        if (existing != null) {
            // 已存在：直接重发 ACK，不重复投递
            sendAck(senderId, req.getClientMsgId(), existing.getId(), "SENT", null, null);
            return;
        }

        // 3. 业务权限校验
        Long receiverId = null;
        Long groupId = null;
        Long conversationId;
        List<GroupMember> groupMembers = List.of();
        if ("PRIVATE".equals(req.getConversationType())) {
            receiverId = req.getTargetId();
            if (Objects.equals(senderId, receiverId)) {
                throw new BizException(ErrorCode.CANNOT_ADD_SELF);
            }
            if (!canPrivateChat(senderId, receiverId)) {
                throw new BizException(ErrorCode.NOT_FRIEND);
            }
            // 会话行按 owner 维度各建一份：发送方与接收方各一行
            conversationId = conversationService.ensureConversation(
                    senderId, Conversation.TYPE_PRIVATE, receiverId);
            conversationService.ensureConversation(
                    receiverId, Conversation.TYPE_PRIVATE, senderId);
        } else {
            groupId = req.getTargetId();
            // 群消息校验：发送者须为在群成员且群未解散（spec 5.4.3.2）
            chatGroupService.checkSendable(groupId, senderId);
            conversationId = conversationService.ensureConversation(
                    senderId, Conversation.TYPE_GROUP, groupId);
            groupMembers = chatGroupService.activeMembers(groupId);
        }

        // 4. 媒体消息：校验媒体已就绪
        Long mediaId = null;
        if (req.getMediaInfo() != null && StringUtils.hasText(req.getMediaInfo().getFileId())) {
            MediaAsset asset = mediaAssetMapper.selectOne(
                    new LambdaQueryWrapper<MediaAsset>()
                            .eq(MediaAsset::getFileUuid, req.getMediaInfo().getFileId())
                            .last("LIMIT 1"));
            if (asset == null || !Objects.equals(asset.getAssetStatus(), MediaAsset.STATUS_AVAILABLE)) {
                throw new BizException(ErrorCode.MSG_MEDIA_NOT_READY);
            }
            mediaId = asset.getId();
        }

        // 5. 持久化消息
        Message msg = new Message();
        msg.setClientMsgId(req.getClientMsgId());
        msg.setConversationType("PRIVATE".equals(req.getConversationType())
                ? Conversation.TYPE_PRIVATE : Conversation.TYPE_GROUP);
        msg.setConversationId(conversationId);
        msg.setSenderId(senderId);
        msg.setReceiverId(receiverId);
        msg.setGroupId(groupId);
        msg.setMsgType(mapMsgType(req.getMsgType()));
        msg.setContent(req.getContent());
        msg.setMediaId(mediaId);
        msg.setExtra(normalizeExtra(req.getExtra(), groupId));
        msg.setStatus(Message.STATUS_SENT);
        msg.setSendTime(LocalDateTime.now());
        try {
            messageMapper.insert(msg);
        } catch (DuplicateKeyException e) {
            // 并发重复：视为已处理
            Message dup = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                    .eq(Message::getClientMsgId, req.getClientMsgId()).last("LIMIT 1"));
            if (dup != null) {
                sendAck(senderId, req.getClientMsgId(), dup.getId(), "SENT", null, null);
                return;
            }
            throw e;
        }

        // 6. 更新会话最后消息摘要
        // 会话行按 owner 维度存储：发送方、接收方（单聊）与全部在群成员（群聊）
        // 各自维护自己名下的一行，否则接收方/群成员在会话列表里看不到新消息
        if (receiverId != null) {
            conversationService.touchConversation(senderId, Conversation.TYPE_PRIVATE,
                    receiverId, msg.getId(), msg.getSendTime());
            conversationService.touchConversation(receiverId, Conversation.TYPE_PRIVATE,
                    senderId, msg.getId(), msg.getSendTime());
        } else {
            conversationService.touchConversation(senderId, Conversation.TYPE_GROUP,
                    groupId, msg.getId(), msg.getSendTime());
            for (GroupMember m : groupMembers) {
                if (Objects.equals(m.getUserId(), senderId)) {
                    continue;
                }
                // 群成员各自建行，保证每个成员的会话列表都能看到该群（spec 5.4.1.3）
                conversationService.ensureConversation(m.getUserId(),
                        Conversation.TYPE_GROUP, groupId);
                conversationService.touchConversation(m.getUserId(), Conversation.TYPE_GROUP,
                        groupId, msg.getId(), msg.getSendTime());
            }
        }

        // 7. ACK 发送方
        sendAck(senderId, req.getClientMsgId(), msg.getId(), "SENT", toMillis(msg.getSendTime()), null);

        // 8. 投递消息
        if ("PRIVATE".equals(req.getConversationType())) {
            deliverToUser(receiverId, msg, senderId);
        } else {
            // 群广播：在群成员全部收到（含发送者），离线成员写离线表
            User sender = userMapper.selectById(senderId);
            MessageVO vo = toVO(msg, sender);
            for (GroupMember m : groupMembers) {
                deliverToUser(m.getUserId(), msg, vo);
            }
        }
    }

    private void validateMessage(ChatMessageRequest req) {
        if ("TEXT".equals(req.getMsgType()) || "EMOJI".equals(req.getMsgType())) {
            String content = req.getContent();
            if (!StringUtils.hasText(content) || content.trim().isEmpty()) {
                throw new BizException(ErrorCode.MSG_CONTENT_INVALID);
            }
            if (content.length() > 5000) {
                throw new BizException(ErrorCode.MSG_TOO_LONG);
            }
        }
        if (("VOICE".equals(req.getMsgType()) || "VIDEO".equals(req.getMsgType())
                || "FILE".equals(req.getMsgType()))
                && (req.getMediaInfo() == null
                || !StringUtils.hasText(req.getMediaInfo().getFileId()))) {
            throw new BizException(ErrorCode.MSG_CONTENT_INVALID, "媒体消息缺少 fileId");
        }
        if ("VOICE".equals(req.getMsgType())) {
            Integer duration = req.getMediaInfo().getDuration();
            if (duration == null || duration < 1 || duration > 60) {
                throw new BizException(ErrorCode.VOICE_DURATION_INVALID);
            }
        }
        if ("MOMENT".equals(req.getMsgType())) {
            String content = req.getContent();
            if (!StringUtils.hasText(content) || !content.trim().matches("\\d{1,19}")) {
                throw new BizException(ErrorCode.MSG_CONTENT_INVALID, "动态分享缺少动态ID");
            }
        }
    }

    private int mapMsgType(String t) {
        return switch (t) {
            case "EMOJI" -> Message.TYPE_EMOJI;
            case "VOICE" -> Message.TYPE_VOICE;
            case "VIDEO" -> Message.TYPE_VIDEO;
            case "FILE" -> Message.TYPE_FILE;
            case "CALL" -> Message.TYPE_CALL;
            case "MOMENT" -> Message.TYPE_MOMENT;
            case "FORWARD" -> Message.TYPE_FORWARD;
            default -> Message.TYPE_TEXT;
        };
    }

    private void sendAck(Long toUid, String clientMsgId, Long serverMsgId,
                         String status, Long serverTime, String errMsg) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("clientMsgId", clientMsgId);
        payload.put("serverMsgId", serverMsgId);
        payload.put("status", status);
        payload.put("serverTime", serverTime == null ? System.currentTimeMillis() : serverTime);
        if (errMsg != null) payload.put("errorMsg", errMsg);

        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "ACK");
        envelope.put("payload", payload);
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());
        sessionManager.sendToUser(toUid, envelope);
    }

    /** 在线投递；不在线则写离线表 */
    private void deliverToUser(Long receiverId, Message msg, Long senderId) {
        User sender = userMapper.selectById(senderId);
        deliverToUser(receiverId, msg, toVO(msg, sender));
    }

    /** 在线投递（复用已构建的消息视图）；不在线则写离线表 */
    private void deliverToUser(Long receiverId, Message msg, MessageVO vo) {
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("type", "CHAT_MESSAGE");
        envelope.put("payload", vo);
        envelope.put("timestamp", System.currentTimeMillis());
        envelope.put("msgId", UUID.randomUUID().toString());

        boolean delivered = sessionManager.sendToUser(receiverId, envelope);
        if (!delivered) {
            // 写离线表
            OfflineMessage om = new OfflineMessage();
            om.setMessageId(msg.getId());
            om.setReceiverId(receiverId);
            om.setExpireTime(LocalDateTime.now().plusDays(offlineRetentionDays));
            try {
                offlineMessageMapper.insert(om);
            } catch (DuplicateKeyException ignored) {
                // 已存在
            }
        }
    }

    @Override
    @Transactional
    public void forwardMessage(Long senderId, Long sourceMsgId, String conversationType, Long targetId) {
        Message source = messageMapper.selectById(sourceMsgId);
        if (source == null) {
            throw new BizException(ErrorCode.MSG_NOT_FOUND);
        }
        if (Objects.equals(source.getStatus(), Message.STATUS_RECALLED)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "已撤回的消息不能转发");
        }
        // 源消息可见性：私聊双方、群内成员
        boolean visible;
        if (Objects.equals(source.getConversationType(), 2)) {
            visible = source.getGroupId() != null && chatGroupService.activeMembers(source.getGroupId())
                    .stream().anyMatch(m -> Objects.equals(m.getUserId(), senderId));
        } else {
            visible = Objects.equals(source.getSenderId(), senderId)
                    || Objects.equals(source.getReceiverId(), senderId);
        }
        if (!visible) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }

        ChatMessageRequest req = new ChatMessageRequest();
        req.setClientMsgId(UUID.randomUUID().toString());
        req.setConversationType(conversationType);
        req.setTargetId(targetId);
        req.setMsgType(msgTypeName(source.getMsgType()));
        req.setContent(source.getContent());
        if (source.getMediaId() != null) {
            MediaAsset asset = mediaAssetMapper.selectById(source.getMediaId());
            if (asset == null || !Integer.valueOf(1).equals(asset.getAssetStatus())) {
                throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
            }
            ChatMessageRequest.MediaInfoDTO media = new ChatMessageRequest.MediaInfoDTO();
            media.setFileId(asset.getFileUuid());
            media.setFileName(asset.getFileName());
            media.setFileSize(asset.getFileSize());
            media.setMimeType(asset.getMimeType());
            media.setWidth(asset.getWidth());
            media.setHeight(asset.getHeight());
            media.setDuration(asset.getDuration());
            req.setMediaInfo(media);
        }
        if (StringUtils.hasText(source.getExtra())) {
            try {
                req.setExtra(objectMapper.readTree(source.getExtra()));
            } catch (Exception e) {
                log.warn("源消息 extra 解析失败，转发时忽略: msgId={}", sourceMsgId);
            }
        }
        handleChatMessage(senderId, req);
    }

    private String msgTypeName(int type) {
        return switch (type) {
            case Message.TYPE_EMOJI -> "EMOJI";
            case Message.TYPE_VOICE -> "VOICE";
            case Message.TYPE_VIDEO -> "VIDEO";
            case Message.TYPE_FILE -> "FILE";
            case Message.TYPE_CALL -> "CALL";
            case Message.TYPE_MOMENT -> "MOMENT";
            case Message.TYPE_FORWARD -> "FORWARD";
            default -> "TEXT";
        };
    }

    @Override
    public List<MessageVO> history(String conversationType, Long targetId, Long beforeMsgId, int limit) {
        Long uid = com.zhibo.wechat.security.UserContext.requireUserId();
        // 权限校验
        GroupMember groupMember = null;
        if ("PRIVATE".equals(conversationType)) {
            if (!canPrivateChat(uid, targetId) && !Objects.equals(uid, targetId)) {
                throw new BizException(ErrorCode.NOT_FRIEND);
            }
        } else if ("GROUP".equals(conversationType)) {
            // 非群成员禁止查看群消息（spec 5.4.1.2）
            groupMember = chatGroupService.memberOf(targetId, uid);
            if (groupMember == null || !Objects.equals(GroupMember.STATUS_IN, groupMember.getMemberStatus())) {
                throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
            }
        } else {
            throw new BizException(ErrorCode.PARAM_ERROR, "会话类型非法");
        }
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        if ("PRIVATE".equals(conversationType)) {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_PRIVATE)
                    .and(w -> w
                            .and(x -> x.eq(Message::getSenderId, uid).eq(Message::getReceiverId, targetId))
                            .or(x -> x.eq(Message::getSenderId, targetId).eq(Message::getReceiverId, uid)));
        } else {
            // 入群时间隔离：新成员只能看到入群后产生的消息（spec 5.4.1.5）
            wrapper.eq(Message::getConversationType, Conversation.TYPE_GROUP)
                    .eq(Message::getGroupId, targetId)
                    .ge(Message::getSendTime, groupMember.getJoinTime());
        }
        if (beforeMsgId != null) {
            wrapper.lt(Message::getId, beforeMsgId);
        }
        wrapper.orderByDesc(Message::getId).last("LIMIT " + Math.min(limit, 100));
        List<Message> list = messageMapper.selectList(wrapper);
        // 加载发送者
        List<Long> senderIds = list.stream().map(Message::getSenderId).distinct().toList();
        Map<Long, User> userMap = senderIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(senderIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        List<MessageVO> result = new ArrayList<>();
        for (Message m : list) {
            result.add(toVO(m, userMap.get(m.getSenderId())));
        }
        return result;
    }

    @Override
    public List<MessageVO> historyWindow(String conversationType, Long targetId,
                                         Long anchorTime, int spanDays, int limit) {
        Long uid = com.zhibo.wechat.security.UserContext.requireUserId();
        GroupMember groupMember = checkHistoryPermission(conversationType, targetId, uid);
        int days = spanDays <= 0 ? 2 : Math.min(spanDays, 30);
        LocalDateTime windowEnd = anchorTime == null || anchorTime <= 0
                ? LocalDateTime.now()
                : LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(anchorTime),
                ZoneId.systemDefault());
        LocalDateTime windowStart = windowEnd.minusDays(days);

        LambdaQueryWrapper<Message> wrapper = baseHistoryWrapper(conversationType, targetId, uid, groupMember);
        wrapper.ge(Message::getSendTime, windowStart)
                .lt(Message::getSendTime, windowEnd)
                .orderByAsc(Message::getId)
                .last("LIMIT " + Math.min(limit, 500));
        List<Message> list = messageMapper.selectList(wrapper);
        return toVoList(list);
    }

    @Override
    public List<MessageVO> records(String conversationType, Long targetId, String category,
                                   String keyword, Long senderId, String date,
                                   Long beforeId, int limit) {
        Long uid = com.zhibo.wechat.security.UserContext.requireUserId();
        GroupMember groupMember = checkHistoryPermission(conversationType, targetId, uid);
        String cat = category == null ? "ALL" : category.toUpperCase();
        int fetch = Math.min(Math.max(limit, 1), 100);
        // 文件 / 图片与视频两类都要按「媒体类型」再过滤一遍，
        // 多取几倍原始行，过滤后仍能凑满一页
        boolean mediaCategory = "FILE".equals(cat) || "IMAGE_VIDEO".equals(cat);
        int queryLimit = mediaCategory ? Math.min(fetch * 4, 400) : fetch;

        LambdaQueryWrapper<Message> wrapper = baseHistoryWrapper(conversationType, targetId, uid, groupMember);
        // 撤回消息不进历史记录检索
        wrapper.ne(Message::getStatus, Message.STATUS_RECALLED);

        switch (cat) {
            case "FILE" -> wrapper.in(Message::getMsgType,
                    Message.TYPE_FILE, Message.TYPE_VIDEO);
            case "IMAGE_VIDEO" -> wrapper.in(Message::getMsgType,
                    Message.TYPE_FILE, Message.TYPE_VIDEO);
            case "LINK" -> {
                wrapper.eq(Message::getMsgType, Message.TYPE_TEXT);
                if (StringUtils.hasText(keyword)) {
                    wrapper.like(Message::getContent, keyword.trim());
                } else {
                    wrapper.and(w -> w.like(Message::getContent, "http://")
                            .or().like(Message::getContent, "https://")
                            .or().like(Message::getContent, "www."));
                }
            }
            case "DATE" -> {
                if (StringUtils.hasText(date)) {
                    try {
                        java.time.LocalDate d = java.time.LocalDate.parse(date.trim());
                        wrapper.ge(Message::getSendTime, d.atStartOfDay())
                                .lt(Message::getSendTime, d.plusDays(1).atStartOfDay());
                    } catch (RuntimeException e) {
                        throw new BizException(ErrorCode.PARAM_ERROR, "日期格式应为 yyyy-MM-dd");
                    }
                }
            }
            case "MEMBER" -> {
                if (senderId != null) {
                    wrapper.eq(Message::getSenderId, senderId);
                }
            }
            default -> {
                if (StringUtils.hasText(keyword)) {
                    wrapper.like(Message::getContent, keyword.trim());
                }
            }
        }
        if (beforeId != null) {
            wrapper.lt(Message::getId, beforeId);
        }
        wrapper.orderByDesc(Message::getId).last("LIMIT " + queryLimit);
        List<Message> list = messageMapper.selectList(wrapper);
        List<MessageVO> result = toVoList(list);

        // 文件 / 图片与视频按 MIME 与扩展名区分：
        // 图片与视频只保留视觉媒体；文件排除视觉媒体，避免两个分类重复
        if (mediaCategory) {
            boolean wantVisual = "IMAGE_VIDEO".equals(cat);
            result = result.stream()
                    .filter(vo -> isVisualMedia(vo) == wantVisual)
                    .limit(fetch)
                    .toList();
        }
        return result;
    }

    /** 单条消息是否为「图片 / 视频」类视觉媒体 */
    private boolean isVisualMedia(MessageVO vo) {
        if ("VIDEO".equals(vo.getMsgType())) {
            return true;
        }
        String mime = vo.getMediaInfo() == null ? null : vo.getMediaInfo().getMimeType();
        if (mime != null) {
            String lower = mime.toLowerCase();
            if (lower.startsWith("image/") || lower.startsWith("video/")) {
                return true;
            }
            // 音频明确不是视觉媒体；其余（含 application/octet-stream 这类泛型类型）
            // 继续按扩展名判断，避免把没有 MIME 的图片误判成普通文件
            if (lower.startsWith("audio/")) {
                return false;
            }
        }
        String name = vo.getMediaInfo() == null ? null : vo.getMediaInfo().getFileName();
        if (name == null) {
            return false;
        }
        return name.toLowerCase().matches(".*\\.(png|jpe?g|gif|webp|bmp|svg|heic|mp4|mov|avi|mkv|webm|flv)$");
    }

    /** 校验会话查看权限，群聊返回成员记录（用于入群时间隔离） */
    private GroupMember checkHistoryPermission(String conversationType, Long targetId, Long uid) {
        if ("PRIVATE".equals(conversationType)) {
            if (!canPrivateChat(uid, targetId) && !Objects.equals(uid, targetId)) {
                throw new BizException(ErrorCode.NOT_FRIEND);
            }
            return null;
        }
        if ("GROUP".equals(conversationType)) {
            GroupMember member = chatGroupService.memberOf(targetId, uid);
            if (member == null || !Objects.equals(GroupMember.STATUS_IN, member.getMemberStatus())) {
                throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
            }
            return member;
        }
        throw new BizException(ErrorCode.PARAM_ERROR, "会话类型非法");
    }

    /** 会话基础查询条件（私聊双向 / 群聊按群 + 入群时间） */
    private LambdaQueryWrapper<Message> baseHistoryWrapper(String conversationType, Long targetId,
                                                           Long uid, GroupMember groupMember) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        if ("PRIVATE".equals(conversationType)) {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_PRIVATE)
                    .and(w -> w
                            .and(x -> x.eq(Message::getSenderId, uid).eq(Message::getReceiverId, targetId))
                            .or(x -> x.eq(Message::getSenderId, targetId).eq(Message::getReceiverId, uid)));
        } else {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_GROUP)
                    .eq(Message::getGroupId, targetId)
                    .ge(Message::getSendTime, groupMember.getJoinTime());
        }
        return wrapper;
    }

    /** 批量转换为视图（统一加载发送者资料） */
    private List<MessageVO> toVoList(List<Message> list) {
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        List<Long> senderIds = list.stream().map(Message::getSenderId).distinct().toList();
        Map<Long, User> userMap = senderIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(senderIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        List<MessageVO> result = new ArrayList<>(list.size());
        for (Message m : list) {
            result.add(toVO(m, userMap.get(m.getSenderId())));
        }
        return result;
    }

    /** 私聊是否允许：好友，或同处一个已开启「非好友直聊」的群 */
    private boolean canPrivateChat(Long userId, Long peerId) {
        if (friendService.isFriend(userId, peerId)) {
            return true;
        }
        return chatGroupService.hasCommonGroupWithChatPermission(userId, peerId);
    }

    /**
     * 规整扩展信息：限制长度，避免前端塞入超大 JSON。
     * 群聊 @ 提及的成员合法性在发送时不做强校验（成员可能刚退群），
     * 由前端按成员列表渲染未知用户为「所有人」。
     */
    private String normalizeExtra(com.fasterxml.jackson.databind.JsonNode extra, Long groupId) {
        if (extra == null || extra.isNull()) {
            return null;
        }
        String value = extra.toString();
        if (value.length() > 1_000_000) {
            throw new BizException(ErrorCode.PARAM_ERROR, "扩展信息过长");
        }
        return value;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recall(Long userId, String clientMsgId) {
        if (!StringUtils.hasText(clientMsgId)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "缺少消息ID");
        }
        Message msg = messageMapper.selectOne(new LambdaQueryWrapper<Message>()
                .eq(Message::getClientMsgId, clientMsgId).last("LIMIT 1"));
        if (msg == null) {
            throw new BizException(ErrorCode.MSG_NOT_FOUND, "消息不存在");
        }
        if (!Objects.equals(msg.getSenderId(), userId)) {
            throw new BizException(ErrorCode.MSG_RECALL_NOT_ALLOWED, "只能撤回自己发送的消息");
        }
        if (Objects.equals(msg.getStatus(), Message.STATUS_RECALLED)) {
            throw new BizException(ErrorCode.MSG_RECALL_NOT_ALLOWED, "消息已撤回");
        }
        // 发送后 2 分钟内可撤回
        if (msg.getSendTime() != null
                && msg.getSendTime().plusMinutes(RECALL_WINDOW_MINUTES).isBefore(LocalDateTime.now())) {
            throw new BizException(ErrorCode.MSG_RECALL_TIMEOUT, "超过 2 分钟的消息不能撤回");
        }

        msg.setStatus(Message.STATUS_RECALLED);
        msg.setContent(Message.RECALLED_CONTENT);
        messageMapper.updateById(msg);

        // 通知双方：单聊通知收发双方，群聊通知全体成员
        User sender = userMapper.selectById(msg.getSenderId());
        MessageVO vo = toVO(msg, sender);
        if (Objects.equals(msg.getConversationType(), Conversation.TYPE_PRIVATE)) {
            if (msg.getReceiverId() != null) {
                deliverToUser(msg.getReceiverId(), msg, vo);
            }
            deliverToUser(msg.getSenderId(), msg, vo);
        } else if (msg.getGroupId() != null) {
            List<GroupMember> members = chatGroupService.members(msg.getGroupId());
            for (GroupMember m : members) {
                deliverToUser(m.getUserId(), msg, vo);
            }
        }
    }

    private MessageVO toVO(Message m, User sender) {
        MessageVO.MediaInfo mediaInfo = null;
        if (m.getMediaId() != null) {
            MediaAsset asset = mediaAssetMapper.selectById(m.getMediaId());
            if (asset != null) {
                mediaInfo = MessageVO.MediaInfo.builder()
                        .fileId(asset.getFileUuid())
                        .duration(asset.getDuration())
                        .fileName(asset.getFileName())
                        .fileSize(asset.getFileSize())
                        .mimeType(asset.getMimeType())
                        .width(asset.getWidth())
                        .height(asset.getHeight())
                        .build();
            }
        }
        return MessageVO.builder()
                .serverMsgId(m.getId())
                .clientMsgId(m.getClientMsgId())
                .conversationType(m.getConversationType() == Conversation.TYPE_PRIVATE
                        ? "PRIVATE" : "GROUP")
                .targetId(m.getConversationType() == Conversation.TYPE_PRIVATE
                        ? (Objects.equals(m.getSenderId(), sender == null ? null : sender.getId())
                        ? m.getReceiverId() : m.getSenderId())
                        : m.getGroupId())
                .senderId(m.getSenderId())
                .senderNickname(sender == null ? "" : sender.getNickname())
                .senderAvatar(sender == null ? null : sender.getAvatar())
                .msgType(reverseMsgType(m.getMsgType()))
                .content(m.getContent())
                .mediaInfo(mediaInfo)
                .sendTime(toMillis(m.getSendTime()))
                .recalled(Objects.equals(m.getStatus(), Message.STATUS_RECALLED))
                .extra(m.getExtra())
                .build();
    }

    private String reverseMsgType(int t) {
        return switch (t) {
            case Message.TYPE_EMOJI -> "EMOJI";
            case Message.TYPE_VOICE -> "VOICE";
            case Message.TYPE_VIDEO -> "VIDEO";
            case Message.TYPE_FILE -> "FILE";
            case Message.TYPE_CALL -> "CALL";
            case Message.TYPE_MOMENT -> "MOMENT";
            case Message.TYPE_FORWARD -> "FORWARD";
            default -> "TEXT";
        };
    }

    @Override
    public void deliverOfflineMessages(Long userId) {
        List<OfflineMessage> list = offlineMessageMapper.selectList(
                new LambdaQueryWrapper<OfflineMessage>()
                        .eq(OfflineMessage::getReceiverId, userId)
                        .gt(OfflineMessage::getExpireTime, LocalDateTime.now())
                        .orderByAsc(OfflineMessage::getCreateTime)
                        .last("LIMIT 500"));
        if (list.isEmpty()) return;
        List<Long> msgIds = list.stream().map(OfflineMessage::getMessageId).toList();
        List<Message> msgs = messageMapper.selectBatchIds(msgIds);
        // 按时间升序
        msgs.sort((a, b) -> a.getSendTime().compareTo(b.getSendTime()));
        List<Long> senderIds = msgs.stream().map(Message::getSenderId).distinct().toList();
        Map<Long, User> userMap = senderIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(senderIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        for (Message m : msgs) {
            MessageVO vo = toVO(m, userMap.get(m.getSenderId()));
            Map<String, Object> envelope = new HashMap<>();
            envelope.put("type", "CHAT_MESSAGE");
            envelope.put("payload", vo);
            envelope.put("timestamp", System.currentTimeMillis());
            envelope.put("msgId", UUID.randomUUID().toString());
            sessionManager.sendToUser(userId, envelope);
        }
        log.info("向用户 {} 补投 {} 条离线消息", userId, msgs.size());
    }

    @Override
    public void ackOfflineMessage(Long userId, Long serverMsgId) {
        offlineMessageMapper.delete(new LambdaQueryWrapper<OfflineMessage>()
                .eq(OfflineMessage::getReceiverId, userId)
                .eq(OfflineMessage::getMessageId, serverMsgId));
    }

    private Long toMillis(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
}