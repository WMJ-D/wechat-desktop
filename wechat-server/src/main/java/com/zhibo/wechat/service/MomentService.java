package com.zhibo.wechat.service;

import com.zhibo.wechat.dto.moment.MomentVO;
import com.zhibo.wechat.entity.Moment;

import java.util.List;

/**
 * 好友动态服务
 */
public interface MomentService {

    /**
     * 发布动态。
     *
     * @param visibility      可见范围：1公开 2私密 3部分可见 4不给谁看（默认 1）
     * @param audienceUserIds 可见范围名单（visibility=3/4 时有效）
     */
    Long publish(String text, List<Long> mediaIds, List<Integer> mediaTypes,
                 Integer visibility, List<Long> audienceUserIds);

    /** 好友动态列表（时间倒序） */
    List<Moment> list(Long beforeId, int limit);

    /** 好友动态列表视图（时间倒序，含作者信息与媒体列表） */
    List<MomentVO> listVo(Long beforeId, int limit);

    /**
     * 查看指定用户（自己或好友）的动态列表。
     * 非好友或不在可见范围内的动态不会返回。
     */
    List<MomentVO> listUserMoments(Long authorId, Long beforeId, int limit);

    /** 删除动态（仅作者） */
    void delete(Long id);

    /** 查看单条动态详情（会校验可见范围） */
    MomentVO getVo(Long id);

    /** 修改已发布动态的可见范围（仅作者） */
    void updateVisibility(Long id, Integer visibility, List<Long> audienceUserIds);

    /**
     * 点赞 / 取消点赞（幂等切换）。
     *
     * @return 切换后是否处于已点赞状态
     */
    boolean toggleLike(Long momentId);

    /** 评论列表（时间正序，分页用 beforeId 向前翻页） */
    List<MomentVO.CommentInfo> listComments(Long momentId, Long beforeId, int limit);

    /** 发表评论，返回新评论视图 */
    MomentVO.CommentInfo addComment(Long momentId, String content, Long replyToUserId);
}
