package com.zhibo.wechat.service.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.dto.conversation.ConversationSummaryVO;
import com.zhibo.wechat.dto.friend.UserSearchVO;
import com.zhibo.wechat.dto.message.ChatMessageRequest;
import com.zhibo.wechat.dto.message.MessageVO;
import com.zhibo.wechat.entity.CallRecord;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.CloudFile;
import com.zhibo.wechat.entity.Conversation;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.FriendGroup;
import com.zhibo.wechat.entity.FriendRequest;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.Moment;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.CallRecordMapper;
import com.zhibo.wechat.mapper.ChatGroupMapper;
import com.zhibo.wechat.mapper.CloudFileMapper;
import com.zhibo.wechat.mapper.FriendGroupMapper;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.mapper.FriendRequestMapper;
import com.zhibo.wechat.mapper.GroupMemberMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.MomentMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.service.AuditLogService;
import com.zhibo.wechat.service.ChatGroupService;
import com.zhibo.wechat.service.ConversationService;
import com.zhibo.wechat.service.FriendService;
import com.zhibo.wechat.service.MessageService;
import com.zhibo.wechat.websocket.WebSocketSessionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI 助手工具集（Function Calling）
 * <p>工具只操作「当前用户自己可见」的数据：查询类直接走 Mapper 并按用户维度过滤，
 * 写操作复用既有业务 Service，保证权限校验与消息投递口径一致。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiToolService {

    /** 工具中文名（用于前端展示执行轨迹） */
    public static final Map<String, String> TOOL_TITLES = Map.ofEntries(
            Map.entry("get_overview", "我的概况"),
            Map.entry("query_friends", "好友查询"),
            Map.entry("query_groups", "群聊查询"),
            Map.entry("query_group_members", "群成员查询"),
            Map.entry("query_recent_messages", "最近消息"),
            Map.entry("search_messages", "聊天记录搜索"),
            Map.entry("query_moments", "动态查询"),
            Map.entry("query_cloud_files", "云盘文件查询"),
            Map.entry("query_unread_conversations", "未读会话查询"),
            Map.entry("query_friend_requests", "好友申请查询"),
            Map.entry("query_call_records", "通话记录查询"),
            Map.entry("search_users", "搜索用户"),
            Map.entry("navigate_page", "页面跳转"),
            Map.entry("open_chat", "打开聊天窗口"),
            Map.entry("send_message", "发送消息"),
            Map.entry("set_friend_remark", "设置好友备注")
    );

    /** 页面标识 → 前端路由名 */
    private static final Map<String, String> PAGE_ROUTES = Map.of(
            "chat", "Chat",
            "friends", "Friends",
            "groups", "Groups",
            "moments", "Moments",
            "cloud", "Cloud",
            "profile", "Profile"
    );

    /** 页面标识 → 中文名 */
    private static final Map<String, String> PAGE_NAMES = Map.of(
            "chat", "消息",
            "friends", "好友",
            "groups", "群聊",
            "moments", "动态",
            "cloud", "云盘",
            "profile", "个人资料"
    );

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final UserMapper userMapper;
    private final FriendMapper friendMapper;
    private final FriendGroupMapper friendGroupMapper;
    private final FriendRequestMapper friendRequestMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final ChatGroupMapper chatGroupMapper;
    private final MessageMapper messageMapper;
    private final MomentMapper momentMapper;
    private final CloudFileMapper cloudFileMapper;
    private final CallRecordMapper callRecordMapper;
    private final MessageService messageService;
    private final FriendService friendService;
    private final ChatGroupService chatGroupService;
    private final ConversationService conversationService;
    private final WebSocketSessionManager sessionManager;
    private final AuditLogService auditLogService;

    // ==================== 工具定义 ====================

    public List<Map<String, Object>> toolDefs() {
        List<Map<String, Object>> defs = new ArrayList<>();
        defs.add(fn("get_overview", "获取当前用户的概况：昵称、账号、好友数、群聊数、待处理好友申请数、未读消息数、云盘已用空间。回答\"我有多少好友/多少未读\"这类问题优先用它。", Map.of()));
        defs.add(fn("query_friends", "查询我的好友列表，可按关键词（昵称/账号/备注）筛选，返回好友ID、昵称、备注、所属分组与在线状态。", Map.of(
                "keyword", prop("string", "昵称、账号或备注的关键词，可选"),
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(fn("query_groups", "查询我加入的群聊，返回群ID、群名称、成员数、我的角色、群公告。", Map.of(
                "keyword", prop("string", "群名称关键词，可选"),
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(requiredFn("query_group_members", "查询某个群的成员列表（群ID、昵称、群昵称、角色）。需要先通过 query_groups 拿到群ID。", Map.of(
                "group_id", prop("integer", "群ID")
        ), List.of("group_id")));
        defs.add(requiredFn("query_recent_messages", "查询某个会话最近的消息。conversation_type=PRIVATE 时 target_id 为对方用户ID，GROUP 时为群ID。", Map.of(
                "conversation_type", prop("string", "PRIVATE=单聊，GROUP=群聊"),
                "target_id", prop("integer", "单聊为对方用户ID，群聊为群ID"),
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        ), List.of("conversation_type", "target_id")));
        defs.add(requiredFn("search_messages", "在聊天记录中按关键词搜索消息，可限定会话与日期范围。只返回当前用户可见的消息。", Map.of(
                "keyword", prop("string", "消息内容关键词"),
                "conversation_type", prop("string", "PRIVATE=单聊，GROUP=群聊；不传表示全部会话"),
                "target_id", prop("integer", "指定会话时填对方用户ID或群ID"),
                "start", prop("string", "开始日期，格式 YYYY-MM-DD"),
                "end", prop("string", "结束日期，格式 YYYY-MM-DD"),
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        ), List.of("keyword")));
        defs.add(fn("query_moments", "查询好友动态（本人与好友的公开动态），返回动态ID、作者、正文与发布时间。", Map.of(
                "only_mine", prop("boolean", "true=只看自己发布的动态"),
                "limit", prop("integer", "返回条数上限，默认10，最大30")
        )));
        defs.add(fn("query_cloud_files", "查询我的云盘文件列表，可按文件名关键词筛选。", Map.of(
                "keyword", prop("string", "文件名关键词，可选"),
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(fn("query_unread_conversations", "查询有未读消息的会话明细（会话名、未读条数、最后一条消息摘要）。回答\"谁给我发消息了\"\"哪些会话没看\"这类问题用它。", Map.of(
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(fn("query_friend_requests", "查询我收到的待处理好友申请（申请人、验证说明、申请时间）。", Map.of(
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(fn("query_call_records", "查询我的音视频通话记录（呼出/呼入、对方、通话类型、结果、时长）。", Map.of(
                "limit", prop("integer", "返回条数上限，默认20，最大50")
        )));
        defs.add(requiredFn("search_users", "按账号或昵称搜索平台用户，返回用户ID与关系状态（已是好友/已发出申请/已收到申请/陌生人）。加好友或发消息前不确定对方ID时先用它。", Map.of(
                "keyword", prop("string", "账号或昵称关键词"),
                "type", prop("string", "account=按账号精确匹配，nickname=按昵称模糊匹配（默认）")
        ), List.of("keyword")));
        defs.add(requiredFn("navigate_page", "打开系统的功能页面。用户说\"打开/去/看看 xx 页面\"时调用。", Map.of(
                "page", prop("string", "页面标识：chat=消息，friends=好友，groups=群聊，moments=动态，cloud=云盘，profile=个人资料")
        ), List.of("page")));
        defs.add(requiredFn("open_chat", "打开与某个好友或某个群的聊天窗口，便于用户查看对话。", Map.of(
                "conversation_type", prop("string", "PRIVATE=单聊，GROUP=群聊"),
                "target_id", prop("integer", "单聊为对方用户ID，群聊为群ID")
        ), List.of("conversation_type", "target_id")));
        defs.add(requiredFn("send_message", "给好友或群发送一条文字消息。写操作，会真实发送并推送给对方。必须在用户明确要求发送且内容明确时才调用。", Map.of(
                "conversation_type", prop("string", "PRIVATE=单聊，GROUP=群聊"),
                "target_id", prop("integer", "单聊为对方用户ID，群聊为群ID"),
                "content", prop("string", "要发送的文字内容，1~5000 字")
        ), List.of("conversation_type", "target_id", "content")));
        defs.add(requiredFn("set_friend_remark", "设置或清除某个好友的备注名（仅自己可见）。写操作。", Map.of(
                "friend_user_id", prop("integer", "好友的用户ID"),
                "remark", prop("string", "备注名，≤64 字；传空字符串表示清除备注")
        ), List.of("friend_user_id")));
        return defs;
    }

    // ==================== 工具执行分发 ====================

    public Map<String, Object> exec(String name, Map<String, Object> rawArgs, Long userId) {
        Map<String, Object> args = rawArgs == null ? Map.of() : rawArgs;
        return switch (name == null ? "" : name) {
            case "get_overview" -> getOverview(userId);
            case "query_friends" -> queryFriends(args, userId);
            case "query_groups" -> queryGroups(args, userId);
            case "query_group_members" -> queryGroupMembers(args, userId);
            case "query_recent_messages" -> queryRecentMessages(args);
            case "search_messages" -> searchMessages(args, userId);
            case "query_moments" -> queryMoments(args, userId);
            case "query_cloud_files" -> queryCloudFiles(args, userId);
            case "query_unread_conversations" -> queryUnreadConversations(args);
            case "query_friend_requests" -> queryFriendRequests(args, userId);
            case "query_call_records" -> queryCallRecords(args, userId);
            case "search_users" -> searchUsers(args);
            case "navigate_page" -> navigatePage(args);
            case "open_chat" -> openChat(args, userId);
            case "send_message" -> sendMessage(args, userId);
            case "set_friend_remark" -> setFriendRemark(args, userId);
            default -> fail("不支持的工具：" + name);
        };
    }

    // ==================== 查询类工具 ====================

    private Map<String, Object> getOverview(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            return fail("用户不存在");
        }
        long friends = count(friendMapper.selectCount(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, userId)));
        long groups = count(groupMemberMapper.selectCount(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getUserId, userId)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)));
        long pending = count(friendRequestMapper.selectCount(new LambdaQueryWrapper<FriendRequest>()
                .eq(FriendRequest::getToUserId, userId)
                .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING)));
        int unread = conversationService.unreadTotal();
        long usedBytes = user.getCloudUsedBytes() == null ? 0L : user.getCloudUsedBytes();
        return ok("已获取我的概况", mapOf(
                "user_id", user.getId(),
                "nickname", nvl(user.getNickname()),
                "account", nvl(user.getAccount()),
                "friend_count", friends,
                "group_count", groups,
                "pending_friend_requests", pending,
                "unread_total", unread,
                "cloud_used_mb", Math.round(usedBytes / 1024.0 / 1024.0 * 10) / 10.0
        ));
    }

    private Map<String, Object> queryFriends(Map<String, Object> args, Long userId) {
        List<Friend> friends = friendMapper.selectList(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, userId));
        if (friends.isEmpty()) {
            return ok("暂无好友", mapOf("total", 0, "list", List.of()));
        }
        Map<Long, User> userMap = loadUsers(friends.stream().map(Friend::getFriendId).toList());
        Map<Long, String> groupNames = friendGroupMapper.selectList(new LambdaQueryWrapper<FriendGroup>()
                        .eq(FriendGroup::getUserId, userId))
                .stream().collect(Collectors.toMap(FriendGroup::getId, FriendGroup::getName, (a, b) -> a));

        String keyword = blankToNull(str(args.get("keyword")));
        List<Map<String, Object>> all = new ArrayList<>();
        for (Friend f : friends) {
            User u = userMap.get(f.getFriendId());
            if (u == null) {
                continue;
            }
            if (keyword != null && !matches(keyword, u.getNickname(), u.getAccount(), f.getRemark())) {
                continue;
            }
            all.add(mapOf(
                    "user_id", u.getId(),
                    "account", nvl(u.getAccount()),
                    "nickname", nvl(u.getNickname()),
                    "remark", nvl(f.getRemark()),
                    "group_name", nvl(groupNames.get(f.getGroupId())),
                    "online", sessionManager.isOnline(u.getId())
            ));
        }
        List<Map<String, Object>> list = limit(all, args.get("limit"), 20, 50);
        return ok("共 " + all.size() + " 位好友，返回 " + list.size() + " 条",
                mapOf("total", all.size(), "list", list));
    }

    private Map<String, Object> queryGroups(Map<String, Object> args, Long userId) {
        List<GroupMember> memberships = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getUserId, userId)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN));
        if (memberships.isEmpty()) {
            return ok("暂未加入任何群聊", mapOf("total", 0, "list", List.of()));
        }
        Map<Long, ChatGroup> groupMap = chatGroupMapper.selectBatchIds(
                        memberships.stream().map(GroupMember::getGroupId).distinct().toList())
                .stream().collect(Collectors.toMap(ChatGroup::getId, Function.identity(), (a, b) -> a));

        String keyword = blankToNull(str(args.get("keyword")));
        List<Map<String, Object>> all = new ArrayList<>();
        for (GroupMember m : memberships) {
            ChatGroup g = groupMap.get(m.getGroupId());
            if (g == null || !Objects.equals(g.getGroupStatus(), ChatGroup.STATUS_NORMAL)) {
                continue;
            }
            if (keyword != null && !matches(keyword, g.getName())) {
                continue;
            }
            long memberCount = count(groupMemberMapper.selectCount(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getGroupId, g.getId())
                    .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)));
            all.add(mapOf(
                    "group_id", g.getId(),
                    "name", nvl(g.getName()),
                    "member_count", memberCount,
                    "my_role", roleText(m.getMemberRole()),
                    "notice", nvl(g.getNotice()),
                    "allow_non_friend_chat", Objects.equals(g.getAllowNonFriendChat(), 1)
            ));
        }
        List<Map<String, Object>> list = limit(all, args.get("limit"), 20, 50);
        return ok("共 " + all.size() + " 个群聊，返回 " + list.size() + " 条",
                mapOf("total", all.size(), "list", list));
    }

    private Map<String, Object> queryGroupMembers(Map<String, Object> args, Long userId) {
        Long groupId = toLong(args.get("group_id"));
        if (groupId == null || groupId <= 0) {
            return fail("请提供群ID");
        }
        GroupMember me = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getUserId, userId)
                .last("LIMIT 1"));
        if (me == null || !Objects.equals(me.getMemberStatus(), GroupMember.STATUS_IN)) {
            return fail("你不在该群内，无法查看成员");
        }
        List<GroupMember> members = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, groupId)
                .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN));
        Map<Long, User> userMap = loadUsers(members.stream().map(GroupMember::getUserId).toList());
        List<Map<String, Object>> list = new ArrayList<>();
        for (GroupMember m : members) {
            User u = userMap.get(m.getUserId());
            if (u == null) {
                continue;
            }
            list.add(mapOf(
                    "user_id", u.getId(),
                    "account", nvl(u.getAccount()),
                    "nickname", nvl(u.getNickname()),
                    "group_nickname", nvl(m.getGroupNickname()),
                    "role", roleText(m.getMemberRole())
            ));
        }
        return ok("群成员共 " + list.size() + " 人", mapOf("group_id", groupId, "list", list));
    }

    private Map<String, Object> queryRecentMessages(Map<String, Object> args) {
        String type = normalizeConversationType(str(args.get("conversation_type")));
        Long targetId = toLong(args.get("target_id"));
        if (type == null || targetId == null || targetId <= 0) {
            return fail("conversation_type 需为 PRIVATE 或 GROUP，target_id 需为正整数");
        }
        int limit = limitOf(args.get("limit"), 20, 50);
        List<MessageVO> messages = messageService.history(type, targetId, null, limit);
        List<Map<String, Object>> list = new ArrayList<>();
        for (MessageVO m : messages) {
            list.add(mapOf(
                    "message_id", m.getServerMsgId(),
                    "sender_id", m.getSenderId(),
                    "sender", nvl(m.getSenderNickname()),
                    "msg_type", nvl(m.getMsgType()),
                    "content", plain(cut(nvl(m.getContent()), 200)),
                    "send_time", millisToText(m.getSendTime())
            ));
        }
        return ok("最近 " + list.size() + " 条消息（按时间倒序）",
                mapOf("conversation_type", type, "target_id", targetId, "list", list));
    }

    private Map<String, Object> searchMessages(Map<String, Object> args, Long userId) {
        String keyword = blankToNull(str(args.get("keyword")));
        if (keyword == null) {
            return fail("请提供搜索关键词");
        }
        String type = normalizeConversationType(str(args.get("conversation_type")));
        Long targetId = toLong(args.get("target_id"));
        int limit = limitOf(args.get("limit"), 20, 50);

        LambdaQueryWrapper<Message> wrapper = new LambdaQueryWrapper<Message>()
                .ne(Message::getStatus, Message.STATUS_RECALLED)
                .like(Message::getContent, keyword);
        applyDateRange(wrapper, str(args.get("start")), str(args.get("end")));

        if ("PRIVATE".equals(type)) {
            wrapper.eq(Message::getConversationType, Conversation.TYPE_PRIVATE);
            if (targetId != null && targetId > 0) {
                wrapper.and(w -> w
                        .and(x -> x.eq(Message::getSenderId, userId).eq(Message::getReceiverId, targetId))
                        .or(x -> x.eq(Message::getSenderId, targetId).eq(Message::getReceiverId, userId)));
            } else {
                wrapper.and(w -> w.eq(Message::getSenderId, userId).or().eq(Message::getReceiverId, userId));
            }
        } else if ("GROUP".equals(type)) {
            List<GroupMember> memberships = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getUserId, userId)
                    .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)).stream()
                    .filter(m -> targetId == null || targetId <= 0 || Objects.equals(m.getGroupId(), targetId))
                    .toList();
            if (memberships.isEmpty()) {
                return ok("没有可搜索的群聊记录", mapOf("total", 0, "list", List.of()));
            }
            wrapper.eq(Message::getConversationType, Conversation.TYPE_GROUP);
            // 入群时间隔离：新成员看不到入群前的消息
            wrapper.and(w -> {
                for (int i = 0; i < memberships.size(); i++) {
                    GroupMember m = memberships.get(i);
                    Long groupId = m.getGroupId();
                    LocalDateTime joinTime = m.getJoinTime();
                    if (i == 0) {
                        w.and(x -> x.eq(Message::getGroupId, groupId).ge(Message::getSendTime, joinTime));
                    } else {
                        w.or(x -> x.eq(Message::getGroupId, groupId).ge(Message::getSendTime, joinTime));
                    }
                }
            });
        } else {
            // 全部会话：单聊（收发双方）+ 我所在群（按入群时间隔离）
            List<GroupMember> memberships = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                    .eq(GroupMember::getUserId, userId)
                    .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN));
            wrapper.and(w -> {
                w.and(p -> p.eq(Message::getConversationType, Conversation.TYPE_PRIVATE)
                        .and(x -> x.eq(Message::getSenderId, userId).or().eq(Message::getReceiverId, userId)));
                for (GroupMember m : memberships) {
                    Long groupId = m.getGroupId();
                    LocalDateTime joinTime = m.getJoinTime();
                    w.or(g -> g.eq(Message::getConversationType, Conversation.TYPE_GROUP)
                            .eq(Message::getGroupId, groupId)
                            .ge(Message::getSendTime, joinTime));
                }
            });
        }

        wrapper.orderByDesc(Message::getId).last("LIMIT " + limit);
        List<Message> rows = messageMapper.selectList(wrapper);
        Map<Long, User> userMap = loadUsers(rows.stream().map(Message::getSenderId).distinct().toList());
        List<Map<String, Object>> list = new ArrayList<>();
        for (Message m : rows) {
            User sender = userMap.get(m.getSenderId());
            list.add(mapOf(
                    "message_id", m.getId(),
                    "conversation_type", Objects.equals(m.getConversationType(), Conversation.TYPE_GROUP)
                            ? "GROUP" : "PRIVATE",
                    "target_id", Objects.equals(m.getConversationType(), Conversation.TYPE_GROUP)
                            ? m.getGroupId() : (Objects.equals(m.getSenderId(), userId)
                            ? m.getReceiverId() : m.getSenderId()),
                    "sender_id", m.getSenderId(),
                    "sender", sender == null ? "" : nvl(sender.getNickname()),
                    "content", plain(cut(nvl(m.getContent()), 200)),
                    "send_time", m.getSendTime() == null ? "" : DATE_TIME.format(m.getSendTime())
            ));
        }
        return ok("找到 " + list.size() + " 条匹配消息", mapOf("total", list.size(), "list", list));
    }

    private Map<String, Object> queryMoments(Map<String, Object> args, Long userId) {
        boolean onlyMine = isTruthy(args.get("only_mine"));
        int limit = limitOf(args.get("limit"), 10, 30);
        List<Long> friendIds = friendMapper.selectList(new LambdaQueryWrapper<Friend>()
                        .eq(Friend::getUserId, userId))
                .stream().map(Friend::getFriendId).distinct().toList();

        LambdaQueryWrapper<Moment> wrapper = new LambdaQueryWrapper<Moment>()
                .eq(Moment::getMomentStatus, Moment.STATUS_NORMAL);
        if (onlyMine) {
            wrapper.eq(Moment::getAuthorId, userId);
        } else {
            wrapper.and(w -> {
                w.eq(Moment::getAuthorId, userId);
                if (!friendIds.isEmpty()) {
                    w.or(x -> x.eq(Moment::getVisibility, Moment.VISIBLE_PUBLIC)
                            .in(Moment::getAuthorId, friendIds));
                }
            });
        }
        wrapper.orderByDesc(Moment::getPublishTime).last("LIMIT " + limit);
        List<Moment> rows = momentMapper.selectList(wrapper);
        Map<Long, User> userMap = loadUsers(rows.stream().map(Moment::getAuthorId).distinct().toList());
        List<Map<String, Object>> list = new ArrayList<>();
        for (Moment m : rows) {
            User author = userMap.get(m.getAuthorId());
            list.add(mapOf(
                    "moment_id", m.getId(),
                    "author_id", m.getAuthorId(),
                    "author", author == null ? "" : nvl(author.getNickname()),
                    "text", cut(nvl(m.getText()), 200),
                    "publish_time", m.getPublishTime() == null ? "" : DATE_TIME.format(m.getPublishTime())
            ));
        }
        return ok("共 " + list.size() + " 条动态", mapOf("list", list));
    }

    private Map<String, Object> queryCloudFiles(Map<String, Object> args, Long userId) {
        String keyword = blankToNull(str(args.get("keyword")));
        LambdaQueryWrapper<CloudFile> wrapper = new LambdaQueryWrapper<CloudFile>()
                .eq(CloudFile::getOwnerId, userId)
                .eq(CloudFile::getFileStatus, CloudFile.STATUS_AVAILABLE);
        if (keyword != null) {
            wrapper.like(CloudFile::getFileName, keyword);
        }
        wrapper.orderByDesc(CloudFile::getUploadTime)
                .last("LIMIT " + limitOf(args.get("limit"), 20, 50));
        List<CloudFile> rows = cloudFileMapper.selectList(wrapper);
        List<Map<String, Object>> list = new ArrayList<>();
        for (CloudFile f : rows) {
            long size = f.getFileSize() == null ? 0L : f.getFileSize();
            list.add(mapOf(
                    "file_id", f.getId(),
                    "file_name", nvl(f.getFileName()),
                    "size_mb", Math.round(size / 1024.0 / 1024.0 * 100) / 100.0,
                    "upload_time", f.getUploadTime() == null ? "" : DATE_TIME.format(f.getUploadTime())
            ));
        }
        return ok("共 " + list.size() + " 个云盘文件", mapOf("list", list));
    }

    private Map<String, Object> queryUnreadConversations(Map<String, Object> args) {
        List<ConversationSummaryVO> all = conversationService.listConversations();
        List<Map<String, Object>> unread = new ArrayList<>();
        int total = 0;
        for (ConversationSummaryVO c : all) {
            int count = c.getUnreadCount() == null ? 0 : c.getUnreadCount();
            if (count <= 0) {
                continue;
            }
            total += count;
            unread.add(mapOf(
                    "conversation_id", nvl(c.getConversationId()),
                    "conversation_type", nvl(c.getConversationType()),
                    "target_id", c.getTargetId(),
                    "target_name", nvl(c.getTargetName()),
                    "unread_count", count,
                    "last_message", plain(cut(nvl(c.getLastMsgContent()), 100)),
                    "last_time", millisToText(c.getLastMsgTime())
            ));
        }
        List<Map<String, Object>> list = limit(unread, args.get("limit"), 20, 50);
        return ok("共 " + unread.size() + " 个会话有未读消息，合计 " + total + " 条，返回 " + list.size() + " 条",
                mapOf("conversation_count", unread.size(), "unread_total", total, "list", list));
    }

    private Map<String, Object> queryFriendRequests(Map<String, Object> args, Long userId) {
        List<FriendRequest> rows = friendRequestMapper.selectList(new LambdaQueryWrapper<FriendRequest>()
                .eq(FriendRequest::getToUserId, userId)
                .eq(FriendRequest::getRequestStatus, FriendRequest.STATUS_PENDING)
                .orderByDesc(FriendRequest::getRequestTime)
                .last("LIMIT " + limitOf(args.get("limit"), 20, 50)));
        Map<Long, User> userMap = loadUsers(rows.stream().map(FriendRequest::getFromUserId).toList());
        List<Map<String, Object>> list = new ArrayList<>();
        for (FriendRequest r : rows) {
            User from = userMap.get(r.getFromUserId());
            list.add(mapOf(
                    "request_id", r.getId(),
                    "from_user_id", r.getFromUserId(),
                    "from_nickname", from == null ? "" : nvl(from.getNickname()),
                    "from_account", from == null ? "" : nvl(from.getAccount()),
                    "verify_message", nvl(r.getVerifyMessage()),
                    "request_time", r.getRequestTime() == null ? "" : DATE_TIME.format(r.getRequestTime())
            ));
        }
        return ok("共 " + list.size() + " 条待处理好友申请", mapOf("list", list));
    }

    private Map<String, Object> queryCallRecords(Map<String, Object> args, Long userId) {
        List<CallRecord> rows = callRecordMapper.selectList(new LambdaQueryWrapper<CallRecord>()
                .and(w -> w.eq(CallRecord::getCallerId, userId).or().eq(CallRecord::getCalleeId, userId))
                .orderByDesc(CallRecord::getId)
                .last("LIMIT " + limitOf(args.get("limit"), 20, 50)));
        List<Long> peerIds = new ArrayList<>();
        for (CallRecord r : rows) {
            peerIds.add(Objects.equals(r.getCallerId(), userId) ? r.getCalleeId() : r.getCallerId());
        }
        Map<Long, User> userMap = loadUsers(peerIds);
        List<Map<String, Object>> list = new ArrayList<>();
        for (CallRecord r : rows) {
            boolean outgoing = Objects.equals(r.getCallerId(), userId);
            Long peerId = outgoing ? r.getCalleeId() : r.getCallerId();
            User peer = userMap.get(peerId);
            list.add(mapOf(
                    "call_id", nvl(r.getCallId()),
                    "direction", outgoing ? "呼出" : "呼入",
                    "peer_user_id", peerId,
                    "peer", peer == null ? "" : nvl(peer.getNickname()),
                    "call_type", Objects.equals(r.getCallType(), CallRecord.TYPE_VIDEO) ? "视频" : "语音",
                    "result", callResultText(r.getCallResult()),
                    "duration_seconds", r.getDurationSeconds() == null ? 0 : r.getDurationSeconds(),
                    "time", r.getCreateTime() == null ? "" : DATE_TIME.format(r.getCreateTime())
            ));
        }
        return ok("共 " + list.size() + " 条通话记录", mapOf("list", list));
    }

    private Map<String, Object> searchUsers(Map<String, Object> args) {
        String keyword = blankToNull(str(args.get("keyword")));
        if (keyword == null) {
            return fail("请提供账号或昵称关键词");
        }
        String type = "account".equalsIgnoreCase(str(args.get("type"))) ? "account" : "nickname";
        List<UserSearchVO> rows = friendService.search(keyword, type);
        List<Map<String, Object>> list = new ArrayList<>();
        for (UserSearchVO u : rows) {
            list.add(mapOf(
                    "user_id", u.getUserId(),
                    "account", nvl(u.getAccount()),
                    "nickname", nvl(u.getNickname()),
                    "relation", relationText(u.getRelationStatus())
            ));
        }
        return ok("找到 " + list.size() + " 个用户", mapOf("list", list));
    }

    // ==================== 导航类工具 ====================

    private Map<String, Object> navigatePage(Map<String, Object> args) {
        String page = str(args.get("page"));
        if (page == null || !PAGE_ROUTES.containsKey(page)) {
            return fail("未知页面：" + page);
        }
        Map<String, Object> result = ok("已打开" + PAGE_NAMES.get(page) + "页面", mapOf("page", page));
        result.put("navigate", mapOf(
                "kind", "route",
                "name", PAGE_ROUTES.get(page),
                "title", PAGE_NAMES.get(page)
        ));
        return result;
    }

    private Map<String, Object> openChat(Map<String, Object> args, Long userId) {
        String type = normalizeConversationType(str(args.get("conversation_type")));
        Long targetId = toLong(args.get("target_id"));
        if (type == null || targetId == null || targetId <= 0) {
            return fail("conversation_type 需为 PRIVATE 或 GROUP，target_id 需为正整数");
        }
        Map<String, Object> nav = chatNavigate(type, targetId, userId);
        if (nav == null) {
            return fail("PRIVATE".equals(type) ? "对方不是你的好友，无法打开私聊" : "你不在该群内，无法打开群聊");
        }
        Map<String, Object> result = ok("已打开与「" + nav.get("title") + "」的聊天窗口",
                mapOf("conversation_type", type, "target_id", targetId));
        result.put("navigate", nav);
        return result;
    }

    // ==================== 写操作工具 ====================

    private Map<String, Object> sendMessage(Map<String, Object> args, Long userId) {
        String type = normalizeConversationType(str(args.get("conversation_type")));
        Long targetId = toLong(args.get("target_id"));
        String content = trim(args.get("content"));
        if (type == null || targetId == null || targetId <= 0) {
            return fail("conversation_type 需为 PRIVATE 或 GROUP，target_id 需为正整数");
        }
        if (content.isEmpty() || content.length() > 5000) {
            return fail("消息内容需为 1~5000 字");
        }
        ChatMessageRequest req = new ChatMessageRequest();
        req.setClientMsgId(UUID.randomUUID().toString());
        req.setConversationType(type);
        req.setTargetId(targetId);
        req.setMsgType("TEXT");
        req.setContent(content);
        try {
            messageService.handleChatMessage(userId, req);
        } catch (Exception error) {
            auditLogService.record(userId, "AI", "发送消息", type + ":" + targetId, false, null,
                    cut(content, 200));
            return fail(error.getMessage() == null ? "发送失败" : error.getMessage());
        }
        auditLogService.record(userId, "AI", "发送消息", type + ":" + targetId, true, null, cut(content, 200));
        Map<String, Object> result = ok("消息已发送", mapOf(
                "conversation_type", type,
                "target_id", targetId,
                "content", cut(content, 200)
        ));
        result.put("refresh", List.of("chat"));
        Map<String, Object> nav = chatNavigate(type, targetId, userId);
        if (nav != null) {
            result.put("navigate", nav);
        }
        return result;
    }

    private Map<String, Object> setFriendRemark(Map<String, Object> args, Long userId) {
        Long friendUserId = toLong(args.get("friend_user_id"));
        if (friendUserId == null || friendUserId <= 0) {
            return fail("请提供好友的用户ID");
        }
        String remark = args.get("remark") == null ? "" : String.valueOf(args.get("remark")).trim();
        if (remark.length() > 64) {
            return fail("备注不能超过 64 个字符");
        }
        try {
            friendService.updateRemark(friendUserId, remark);
        } catch (Exception error) {
            auditLogService.record(userId, "AI", "设置好友备注", String.valueOf(friendUserId), false, null, remark);
            return fail(error.getMessage() == null ? "设置备注失败" : error.getMessage());
        }
        auditLogService.record(userId, "AI", "设置好友备注", String.valueOf(friendUserId), true, null, remark);
        Map<String, Object> result = ok(remark.isEmpty() ? "已清除好友备注" : "已设置好友备注为「" + remark + "」",
                mapOf("friend_user_id", friendUserId, "remark", remark));
        result.put("refresh", List.of("friends", "chat"));
        return result;
    }

    // ==================== 内部工具方法 ====================

    /** 构造聊天窗口跳转指令；无权限时返回 null */
    private Map<String, Object> chatNavigate(String type, Long targetId, Long userId) {
        if ("PRIVATE".equals(type)) {
            User peer = userMapper.selectById(targetId);
            if (peer == null) {
                return null;
            }
            boolean allowed = friendService.isFriend(userId, targetId)
                    || chatGroupService.hasCommonGroupWithChatPermission(userId, targetId);
            if (!allowed) {
                return null;
            }
            Friend relation = friendMapper.selectOne(new LambdaQueryWrapper<Friend>()
                    .eq(Friend::getUserId, userId)
                    .eq(Friend::getFriendId, targetId)
                    .last("LIMIT 1"));
            String remark = relation == null ? null : relation.getRemark();
            return mapOf(
                    "kind", "chat",
                    "conversationType", "PRIVATE",
                    "targetId", targetId,
                    "title", nvl(remark == null || remark.isBlank() ? peer.getNickname() : remark),
                    "avatar", nvl(peer.getAvatar())
            );
        }
        GroupMember me = groupMemberMapper.selectOne(new LambdaQueryWrapper<GroupMember>()
                .eq(GroupMember::getGroupId, targetId)
                .eq(GroupMember::getUserId, userId)
                .last("LIMIT 1"));
        if (me == null || !Objects.equals(me.getMemberStatus(), GroupMember.STATUS_IN)) {
            return null;
        }
        ChatGroup group = chatGroupMapper.selectById(targetId);
        if (group == null) {
            return null;
        }
        return mapOf(
                "kind", "chat",
                "conversationType", "GROUP",
                "targetId", targetId,
                "title", nvl(group.getName()),
                "avatar", nvl(group.getAvatar())
        );
    }

    private Map<Long, User> loadUsers(List<Long> ids) {
        List<Long> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        Map<Long, User> map = new HashMap<>();
        userMapper.selectBatchIds(distinct).forEach(u -> map.put(u.getId(), u));
        return map;
    }

    private void applyDateRange(LambdaQueryWrapper<Message> wrapper, String start, String end) {
        LocalDate from = parseDate(start);
        LocalDate to = parseDate(end);
        if (from != null) {
            wrapper.ge(Message::getSendTime, from.atStartOfDay());
        }
        if (to != null) {
            wrapper.lt(Message::getSendTime, to.plusDays(1).atStartOfDay());
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim().substring(0, Math.min(10, value.trim().length())));
        } catch (Exception error) {
            return null;
        }
    }

    private static String normalizeConversationType(String value) {
        if (value == null) {
            return null;
        }
        String upper = value.trim().toUpperCase();
        return "PRIVATE".equals(upper) || "GROUP".equals(upper) ? upper : null;
    }

    private static String roleText(Integer role) {
        if (role == null) {
            return "成员";
        }
        return switch (role) {
            case GroupMember.ROLE_OWNER -> "群主";
            case GroupMember.ROLE_ADMIN -> "管理员";
            default -> "成员";
        };
    }

    private static String callResultText(Integer result) {
        if (result == null) {
            return "未知";
        }
        return switch (result) {
            case CallRecord.RESULT_ANSWERED -> "已接通";
            case CallRecord.RESULT_REJECTED -> "已拒绝";
            case CallRecord.RESULT_CANCELED -> "已取消";
            case CallRecord.RESULT_NO_ANSWER -> "未接听";
            case CallRecord.RESULT_BUSY -> "忙线";
            case CallRecord.RESULT_NETWORK_ERROR -> "异常结束";
            default -> "未知";
        };
    }

    private static String relationText(String status) {
        if (status == null) {
            return "陌生人";
        }
        return switch (status) {
            case "FRIEND" -> "已是好友";
            case "PENDING_SENT" -> "已发出申请";
            case "PENDING_RECEIVED" -> "已收到申请";
            default -> "陌生人";
        };
    }

    private static boolean matches(String keyword, String... values) {
        String lower = keyword.toLowerCase();
        for (String v : values) {
            if (v != null && v.toLowerCase().contains(lower)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> fn(String name, String description, Map<String, Object> properties) {
        return requiredFn(name, description, properties, List.of());
    }

    private static Map<String, Object> requiredFn(String name, String description,
                                                  Map<String, Object> properties, List<String> required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        if (required != null && !required.isEmpty()) {
            parameters.put("required", required);
        }
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        return mapOf("type", "function", "function", function);
    }

    private static Map<String, Object> prop(String type, String description) {
        return mapOf("type", type, "description", description);
    }

    private static Map<String, Object> ok(String summary, Object data) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("summary", summary);
        result.put("data", data);
        return result;
    }

    private static Map<String, Object> fail(String msg) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", false);
        result.put("summary", msg);
        result.put("error", msg);
        return result;
    }

    /** 保持插入顺序的 Map 构造（value 允许为 null） */
    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }

    private static List<Map<String, Object>> limit(List<Map<String, Object>> all, Object limitArg, int def, int max) {
        int n = limitOf(limitArg, def, max);
        return all.size() <= n ? all : all.subList(0, n);
    }

    private static int limitOf(Object value, int def, int max) {
        Long n = toLong(value);
        if (n == null || n <= 0) {
            return def;
        }
        return (int) Math.min(n, max);
    }

    private static long count(Long value) {
        return value == null ? 0L : value;
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Exception error) {
            return null;
        }
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String trim(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String cut(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    /** 富文本消息转纯文本，便于大模型理解 */
    private static String plain(String html) {
        if (html == null || html.isEmpty()) {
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

    private static String millisToText(Long millis) {
        if (millis == null) {
            return "";
        }
        return DATE_TIME.format(LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault()));
    }

    private static boolean isTruthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        String text = String.valueOf(value);
        return "true".equalsIgnoreCase(text) || "1".equals(text);
    }
}
