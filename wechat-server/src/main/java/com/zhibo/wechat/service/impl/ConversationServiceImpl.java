package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.conversation.ConversationSummaryVO;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.Conversation;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.ChatGroupMapper;
import com.zhibo.wechat.mapper.ConversationMapper;
import com.zhibo.wechat.mapper.GroupMemberMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.ConversationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 会话服务实现
 * <p>
 * <b>关键结构</b>：conversation 表按 owner 维度各建一行（唯一键 owner_id + conversation_type + target_id）。
 * message.conversation_id 记录的是「发送方名下」那一侧的会话行ID，因此
 * <b>不能</b>用 message.conversation_id = conversation.id 关联用户自己的会话行，
 * 否则接收方永远统计不到消息（未读恒为 0）。
 * <p>
 * 正确口径：以 (conversation_type, target_id) 关联：
 * <ul>
 *   <li>单聊：message.conversation_type = 1 且 (sender_id = 对方 AND receiver_id = 我) OR (sender_id = 我 AND receiver_id = 对方)</li>
 *   <li>群聊：message.conversation_type = 2 且 message.group_id = 群ID（群消息没有 receiver_id）</li>
 * </ul>
 * 未读数 = 上述消息中 sender_id != 当前用户 且 message.id &gt; 会话行 last_read_msg_id 的条数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConversationServiceImpl implements ConversationService {

    /** 会话ID前缀：单聊 */
    public static final String PREFIX_PRIVATE = "private_";
    /** 会话ID前缀：群聊 */
    public static final String PREFIX_GROUP = "group_";

    private final ConversationMapper conversationMapper;
    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final ChatGroupMapper chatGroupMapper;
    private final GroupMemberMapper groupMemberMapper;

    @Override
    public List<ConversationSummaryVO> listConversations() {
        Long uid = UserContext.requireUserId();
        List<Conversation> rows = conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getOwnerId, uid)
                .orderByDesc(Conversation::getLastMsgTime)
                .orderByDesc(Conversation::getId));
        if (rows.isEmpty()) {
            return List.of();
        }

        // 批量加载单聊对方与群信息，避免逐条查询
        List<Long> userIds = rows.stream()
                .filter(c -> isPrivate(c))
                .map(Conversation::getTargetId)
                .distinct()
                .toList();
        Map<Long, User> userMap = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));

        List<Long> groupIds = rows.stream()
                .filter(c -> isGroup(c))
                .map(Conversation::getTargetId)
                .distinct()
                .toList();
        Map<Long, ChatGroup> groupMap = groupIds.isEmpty() ? Map.of()
                : chatGroupMapper.selectBatchIds(groupIds).stream()
                .collect(Collectors.toMap(ChatGroup::getId, g -> g));

        List<ConversationSummaryVO> result = new ArrayList<>(rows.size());
        for (Conversation row : rows) {
            result.add(toSummary(uid, row, userMap, groupMap));
        }
        // 按最后消息时间倒序（无消息的会话排在最后）
        result.sort(Comparator.comparing(ConversationSummaryVO::getLastMsgTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int markRead(String conversationId) {
        Long uid = UserContext.requireUserId();
        Parsed parsed = parse(conversationId);

        // 群会话必须仍在群才允许推进水位线
        if (parsed.type() == Conversation.TYPE_GROUP) {
            GroupMember member = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getGroupId, parsed.targetId())
                    .eq(GroupMember::getUserId, uid)
                    .last("LIMIT 1"));
            if (member == null || !Objects.equals(GroupMember.STATUS_IN, member.getMemberStatus())) {
                throw new BizException(ErrorCode.GROUP_NOT_IN_OR_DISSOLVED);
            }
        }

        // 水位线推进到该会话当前最后一条消息ID：
        // 以会话行维护的 last_msg_id 为准（缺失时退化为实际最后一条消息ID）
        Message last = findLastMessage(uid, parsed.type(), parsed.targetId());
        Long targetReadId = last == null ? null : last.getId();

        Conversation row = findOwned(uid, parsed.type(), parsed.targetId());
        if (row != null && row.getLastMsgId() != null
                && (targetReadId == null || row.getLastMsgId() > targetReadId)) {
            targetReadId = row.getLastMsgId();
        }
        if (row == null) {
            // 会话行尚未建立：直接按当前水位创建
            row = new Conversation();
            row.setOwnerId(uid);
            row.setConversationType(parsed.type());
            row.setTargetId(parsed.targetId());
            row.setLastReadMsgId(targetReadId);
            try {
                conversationMapper.insert(row);
            } catch (DuplicateKeyException e) {
                row = findOwned(uid, parsed.type(), parsed.targetId());
                if (row == null) {
                    throw e;
                }
            }
            return 0;
        }

        Long current = row.getLastReadMsgId();
        if (targetReadId != null && (current == null || current < targetReadId)) {
            row.setLastReadMsgId(targetReadId);
            conversationMapper.updateById(row);
        }
        return countUnread(uid, row);
    }

    @Override
    public int unreadTotal() {
        Long uid = UserContext.requireUserId();
        List<Conversation> rows = conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getOwnerId, uid));
        int total = 0;
        for (Conversation row : rows) {
            total += countUnread(uid, row);
        }
        return total;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long ensureConversation(Long ownerId, Integer conversationType, Long targetId) {
        if (ownerId == null || conversationType == null || targetId == null) {
            return null;
        }
        Conversation exist = findOwned(ownerId, conversationType, targetId);
        if (exist != null) {
            return exist.getId();
        }
        Conversation row = new Conversation();
        row.setOwnerId(ownerId);
        row.setConversationType(conversationType);
        row.setTargetId(targetId);
        try {
            conversationMapper.insert(row);
            return row.getId();
        } catch (DuplicateKeyException e) {
            Conversation dup = findOwned(ownerId, conversationType, targetId);
            return dup == null ? null : dup.getId();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void touchConversation(Long ownerId, Integer conversationType, Long targetId,
                                  Long msgId, LocalDateTime msgTime) {
        if (ownerId == null || conversationType == null || targetId == null || msgId == null) {
            return;
        }
        Conversation row = findOwned(ownerId, conversationType, targetId);
        if (row == null) {
            row = new Conversation();
            row.setOwnerId(ownerId);
            row.setConversationType(conversationType);
            row.setTargetId(targetId);
            row.setLastMsgId(msgId);
            row.setLastMsgTime(msgTime);
            try {
                conversationMapper.insert(row);
            } catch (DuplicateKeyException ignored) {
                // 并发下已由其他线程创建，忽略
            }
            return;
        }
        // 只前进不回退：并发发送时避免旧消息覆盖新消息摘要
        if (row.getLastMsgId() != null && row.getLastMsgId() >= msgId) {
            return;
        }
        row.setLastMsgId(msgId);
        row.setLastMsgTime(msgTime);
        conversationMapper.updateById(row);
    }

    // ==================== 内部方法 ====================

    private ConversationSummaryVO toSummary(Long uid, Conversation row,
                                            Map<Long, User> userMap, Map<Long, ChatGroup> groupMap) {
        boolean group = isGroup(row);
        String targetName;
        String targetAvatar;
        String status = "ACTIVE";
        if (group) {
            ChatGroup g = groupMap.get(row.getTargetId());
            targetName = g == null ? ("群聊 " + row.getTargetId()) : g.getName();
            targetAvatar = g == null ? null : g.getAvatar();
            status = groupStatus(uid, row.getTargetId(), g);
        } else {
            User u = userMap.get(row.getTargetId());
            targetName = u == null ? ("用户 " + row.getTargetId()) : u.getNickname();
            targetAvatar = u == null ? null : u.getAvatar();
        }

        Message last = findLastMessage(uid, row.getConversationType(), row.getTargetId());
        Long lastMsgId = last == null ? row.getLastMsgId() : last.getId();
        Long lastMsgTime = last == null ? toMillis(row.getLastMsgTime()) : toMillis(last.getSendTime());
        String lastContent = last == null ? null : summaryOf(last, uid);

        return ConversationSummaryVO.builder()
                .conversationId(conversationIdOf(row))
                .conversationType(group ? "GROUP" : "PRIVATE")
                .targetId(row.getTargetId())
                .targetName(targetName)
                .targetAvatar(targetAvatar)
                .lastMsgContent(lastContent)
                .lastMsgId(lastMsgId)
                .lastMsgTime(lastMsgTime)
                .unreadCount(countUnread(uid, row))
                .status(status)
                .build();
    }

    /**
     * 未读数 = 该会话中「对方发来的」且 id &gt; 已读水位线的消息条数。
     * <p>单聊按 sender/receiver 双方定位；群聊按 group_id 定位并排除自己发的。</p>
     */
    private int countUnread(Long uid, Conversation row) {
        long lastReadId = row.getLastReadMsgId() == null ? 0L : row.getLastReadMsgId();
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        if (isGroup(row)) {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_GROUP)
                    .eq(Message::getGroupId, row.getTargetId())
                    .ne(Message::getSenderId, uid)
                    .gt(Message::getId, lastReadId);
            LocalDateTime joinTime = joinTimeOf(uid, row.getTargetId());
            if (joinTime != null) {
                // 新成员不可见入群前消息（spec 5.4.1.5）
                wrapper.ge(Message::getSendTime, joinTime);
            }
        } else {
            Long peer = row.getTargetId();
            wrapper.eq(Message::getConversationType, Conversation.TYPE_PRIVATE)
                    .eq(Message::getSenderId, peer)
                    .eq(Message::getReceiverId, uid)
                    .gt(Message::getId, lastReadId);
        }
        Long count = messageMapper.selectCount(wrapper);
        return count == null ? 0 : count.intValue();
    }

    /** 会话最后一条消息（用于摘要与水位线计算） */
    private Message findLastMessage(Long uid, Integer conversationType, Long targetId) {
        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<>();
        if (Objects.equals(conversationType, Conversation.TYPE_GROUP)) {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_GROUP)
                    .eq(Message::getGroupId, targetId);
            LocalDateTime joinTime = joinTimeOf(uid, targetId);
            if (joinTime != null) {
                wrapper.ge(Message::getSendTime, joinTime);
            }
        } else {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_PRIVATE)
                    .and(w -> w
                            .and(x -> x.eq(Message::getSenderId, uid).eq(Message::getReceiverId, targetId))
                            .or(x -> x.eq(Message::getSenderId, targetId).eq(Message::getReceiverId, uid)));
        }
        wrapper.orderByDesc(Message::getId).last("LIMIT 1");
        return messageMapper.selectOne(wrapper);
    }

    /**
     * 消息摘要文本
     * <p>
     * 通话消息按查看者视角补上「[通话]」前缀与呼叫方向：
     * 发送方即主叫，当前用户是发送方时为「呼出」，否则为「呼入」
     * （spec 5.8.7 / 6.8.3）。口径与前端 utils/callMessage 保持一致。
     */
    private String summaryOf(Message msg, Long uid) {
        if (Objects.equals(msg.getMsgType(), Message.TYPE_CALL)) {
            String direction = Objects.equals(msg.getSenderId(), uid) ? "呼出" : "呼入";
            String content = msg.getContent();
            if (content == null || content.isBlank()) {
                content = "通话";
            }
            return "[通话] " + direction + content;
        }
        if (msg.getContent() != null && !msg.getContent().isBlank()) {
            return plainText(msg.getContent());
        }
        Integer type = msg.getMsgType();
        if (type == null) {
            return "";
        }
        return switch (type) {
            case Message.TYPE_EMOJI -> "[表情]";
            case Message.TYPE_VOICE -> "[语音]";
            case Message.TYPE_VIDEO -> "[视频]";
            case Message.TYPE_FILE -> "[文件]";
            case Message.TYPE_CALL -> "[通话]";
            default -> "[消息]";
        };
    }

    /** 富文本消息的摘要取纯文本，避免会话列表里出现 HTML 标签 */
    private String plainText(String html) {
        if (html == null) {
            return "";
        }
        return html.replaceAll("(?i)<br\\s*/?>", " ")
                .replaceAll("(?i)</(p|div|li|h[1-3])>", " ")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private Conversation findOwned(Long ownerId, Integer conversationType, Long targetId) {
        return conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getOwnerId, ownerId)
                .eq(Conversation::getConversationType, conversationType)
                .eq(Conversation::getTargetId, targetId)
                .last("LIMIT 1"));
    }

    private GroupMember memberOf(Long groupId, Long userId) {
        return groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getUserId, userId)
                .last("LIMIT 1"));
    }

    private LocalDateTime joinTimeOf(Long uid, Long groupId) {
        GroupMember member = memberOf(groupId, uid);
        return member == null ? null : member.getJoinTime();
    }

    private String groupStatus(Long uid, Long groupId, ChatGroup group) {
        if (group != null && Objects.equals(ChatGroup.STATUS_DISSOLVED, group.getGroupStatus())) {
            return "DISSOLVED";
        }
        GroupMember member = memberOf(groupId, uid);
        if (member == null || !Objects.equals(GroupMember.STATUS_IN, member.getMemberStatus())) {
            return "EXITED";
        }
        return "ACTIVE";
    }

    /** 会话ID字符串形式：private_&lt;用户ID&gt; / group_&lt;群ID&gt;（与前端 store/chat.ts 约定一致） */
    public static String conversationIdOf(Conversation row) {
        return (isGroup(row) ? PREFIX_GROUP : PREFIX_PRIVATE) + row.getTargetId();
    }

    private static boolean isPrivate(Conversation row) {
        return Objects.equals(row.getConversationType(), Conversation.TYPE_PRIVATE);
    }

    private static boolean isGroup(Conversation row) {
        return Objects.equals(row.getConversationType(), Conversation.TYPE_GROUP);
    }

    /** 解析会话ID：private_123 / group_456 */
    private Parsed parse(String conversationId) {
        if (conversationId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "会话ID非法");
        }
        String raw = conversationId.trim();
        Integer type;
        String idPart;
        if (raw.startsWith(PREFIX_PRIVATE)) {
            type = Conversation.TYPE_PRIVATE;
            idPart = raw.substring(PREFIX_PRIVATE.length());
        } else if (raw.startsWith(PREFIX_GROUP)) {
            type = Conversation.TYPE_GROUP;
            idPart = raw.substring(PREFIX_GROUP.length());
        } else {
            throw new BizException(ErrorCode.PARAM_ERROR, "会话ID非法");
        }
        long targetId;
        try {
            targetId = Long.parseLong(idPart);
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_ERROR, "会话ID非法");
        }
        if (targetId <= 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "会话ID非法");
        }
        return new Parsed(type, targetId);
    }

    private Long toMillis(LocalDateTime time) {
        return time == null ? null : time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /** 解析后的会话坐标 */
    private record Parsed(Integer type, Long targetId) {
    }
}
