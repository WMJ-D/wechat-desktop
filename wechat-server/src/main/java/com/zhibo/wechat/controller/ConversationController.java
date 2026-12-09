package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.conversation.ConversationReadVO;
import com.zhibo.wechat.dto.conversation.ConversationSummaryVO;
import com.zhibo.wechat.dto.conversation.UnreadTotalVO;
import com.zhibo.wechat.service.ConversationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 会话接口（服务端会话摘要与未读数）
 * <p>会话ID采用字符串形式 private_&lt;对方用户ID&gt; / group_&lt;群ID&gt;，
 * 与前端 store/chat.ts 的本地会话ID约定一致。</p>
 */
@RestController
@RequestMapping("/api/v1/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;

    /** 当前登录用户的会话摘要列表（按最后消息时间倒序） */
    @GetMapping
    public Result<List<ConversationSummaryVO>> list() {
        return Result.ok(conversationService.listConversations());
    }

    /** 标记会话已读：推进该用户在该会话上的已读水位线 */
    @PostMapping("/{conversationId}/read")
    public Result<ConversationReadVO> markRead(@PathVariable String conversationId) {
        int unread = conversationService.markRead(conversationId);
        return Result.ok(ConversationReadVO.builder()
                .conversationId(conversationId)
                .unreadCount(unread)
                .unreadTotal(conversationService.unreadTotal())
                .build());
    }

    /** 当前登录用户全部会话的未读总数（侧栏角标） */
    @GetMapping("/unread-total")
    public Result<UnreadTotalVO> unreadTotal() {
        return Result.ok(UnreadTotalVO.builder()
                .unreadTotal(conversationService.unreadTotal())
                .build());
    }
}
