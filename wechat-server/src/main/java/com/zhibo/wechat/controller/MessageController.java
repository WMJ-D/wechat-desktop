package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.message.MessageVO;
import com.zhibo.wechat.service.MessageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 消息接口
 */
@RestController
@RequestMapping("/api/v1/messages")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;

    /** 历史消息（游标分页） */
    @GetMapping("/history")
    public Result<List<MessageVO>> history(
            @RequestParam String conversationType,
            @RequestParam Long targetId,
            @RequestParam(required = false) Long beforeMsgId,
            @RequestParam(defaultValue = "50") int limit) {
        return Result.ok(messageService.history(conversationType, targetId, beforeMsgId, limit));
    }

    /** 转发已有消息（服务端复制，图片/文件不会丢） */
    @PostMapping("/forward")
    public Result<Void> forward(@RequestBody ForwardRequest body) {
        messageService.forwardMessage(
                com.zhibo.wechat.security.UserContext.requireUserId(),
                body.sourceMsgId(), body.conversationType(), body.targetId());
        return Result.ok();
    }

    public record ForwardRequest(Long sourceMsgId, String conversationType, Long targetId) {
    }

    /** 撤回消息：仅发送者本人可撤回，且需在发送后 2 分钟内 */
    @PostMapping("/recall")
    public Result<Void> recall(@RequestBody Map<String, String> body) {
        messageService.recall(com.zhibo.wechat.security.UserContext.requireUserId(),
                body == null ? null : body.get("clientMsgId"));
        return Result.ok();
    }

    /**
     * 按天窗口查询消息（聊天框一次查 2 天，滚动继续往前加载）。
     *
     * @param anchorTime 锚点时间（毫秒），不传取当前时间；本轮返回 [anchor-2天, anchor)
     */
    @GetMapping("/window")
    public Result<List<MessageVO>> window(
            @RequestParam String conversationType,
            @RequestParam Long targetId,
            @RequestParam(required = false) Long anchorTime,
            @RequestParam(defaultValue = "2") int spanDays,
            @RequestParam(defaultValue = "500") int limit) {
        return Result.ok(messageService.historyWindow(
                conversationType, targetId, anchorTime, spanDays, limit));
    }

    /**
     * 历史聊天记录分类检索。
     *
     * @param category ALL / FILE / IMAGE_VIDEO / LINK / DATE / MEMBER
     */
    @GetMapping("/records")
    public Result<List<MessageVO>> records(
            @RequestParam String conversationType,
            @RequestParam Long targetId,
            @RequestParam(defaultValue = "ALL") String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long senderId,
            @RequestParam(required = false) String date,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "30") int limit) {
        return Result.ok(messageService.records(conversationType, targetId, category,
                keyword, senderId, date, beforeId, limit));
    }
}