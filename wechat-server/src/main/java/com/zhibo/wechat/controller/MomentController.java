package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.moment.MomentVO;
import com.zhibo.wechat.service.MomentService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 好友动态接口
 */
@RestController
@RequestMapping("/api/v1/moments")
@RequiredArgsConstructor
public class MomentController {

    private final MomentService momentService;

    @PostMapping
    public Result<Map<String, Long>> publish(@RequestBody PublishRequest req) {
        Long id = momentService.publish(req.getText(), req.getMediaIds(), req.getMediaTypes(),
                req.getVisibility(), req.getAudienceUserIds());
        return Result.ok(Map.of("momentId", id));
    }

    @GetMapping
    public Result<List<MomentVO>> list(
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(momentService.listVo(beforeId, limit));
    }

    /**
     * 查看某个用户的动态（点击头像 / 昵称进入个人动态页）。
     * 仅本人或好友可看，且逐条应用动态的可见范围设置。
     */
    @GetMapping("/user/{userId}")
    public Result<List<MomentVO>> userMoments(
            @PathVariable Long userId,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(momentService.listUserMoments(userId, beforeId, limit));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        momentService.delete(id);
        return Result.ok();
    }

    /** 单条动态详情（聊天中点击分享卡片进入） */
    @GetMapping("/{id}")
    public Result<MomentVO> detail(@PathVariable Long id) {
        return Result.ok(momentService.getVo(id));
    }

    /** 发布后修改可见范围（仅作者） */
    @PutMapping("/{id}/visibility")
    public Result<Void> updateVisibility(@PathVariable Long id, @RequestBody VisibilityRequest req) {
        momentService.updateVisibility(id, req.getVisibility(), req.getAudienceUserIds());
        return Result.ok();
    }

    /** 点赞 / 取消点赞 */
    @PostMapping("/{id}/like")
    public Result<Map<String, Boolean>> toggleLike(@PathVariable Long id) {
        boolean liked = momentService.toggleLike(id);
        return Result.ok(Map.of("liked", liked));
    }

    /** 评论列表 */
    @GetMapping("/{id}/comments")
    public Result<List<MomentVO.CommentInfo>> comments(
            @PathVariable Long id,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(momentService.listComments(id, beforeId, limit));
    }

    /** 发表评论 */
    @PostMapping("/{id}/comments")
    public Result<MomentVO.CommentInfo> addComment(@PathVariable Long id, @RequestBody CommentRequest req) {
        return Result.ok(momentService.addComment(id, req.getContent(), req.getReplyToUserId()));
    }

    @Data
    public static class VisibilityRequest implements Serializable {
        /** 1公开 2私密 3部分可见 4不给谁看 */
        private Integer visibility;
        private List<Long> audienceUserIds;
    }

    @Data
    public static class CommentRequest implements Serializable {
        private String content;
        /** 回复某条评论的作者（可空） */
        private Long replyToUserId;
    }

    @Data
    public static class PublishRequest implements Serializable {
        private String text;
        private List<Long> mediaIds;
        private List<Integer> mediaTypes;
        /** 1公开 2私密 3部分可见 4不给谁看（不传默认 1） */
        private Integer visibility;
        /** 可见范围名单（部分可见 / 不给谁看时必填） */
        private List<Long> audienceUserIds;
    }
}
