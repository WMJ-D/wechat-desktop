package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.moment.MomentVO;
import com.zhibo.wechat.entity.CloudFile;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.Moment;
import com.zhibo.wechat.entity.MomentAudience;
import com.zhibo.wechat.entity.MomentComment;
import com.zhibo.wechat.entity.MomentLike;
import com.zhibo.wechat.entity.MomentMedia;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.mapper.MediaAssetMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.MomentAudienceMapper;
import com.zhibo.wechat.mapper.MomentCommentMapper;
import com.zhibo.wechat.mapper.MomentLikeMapper;
import com.zhibo.wechat.mapper.MomentMapper;
import com.zhibo.wechat.mapper.MomentMediaMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.CloudFileService;
import com.zhibo.wechat.service.MomentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 好友动态服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MomentServiceImpl implements MomentService {

    private final MomentMapper momentMapper;
    private final MomentMediaMapper momentMediaMapper;
    private final MomentAudienceMapper momentAudienceMapper;
    private final MomentLikeMapper momentLikeMapper;
    private final MomentCommentMapper momentCommentMapper;
    private final FriendMapper friendMapper;
    private final UserMapper userMapper;
    private final MediaAssetMapper mediaAssetMapper;
    private final MessageMapper messageMapper;
    private final CloudFileService cloudFileService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long publish(String text, List<Long> mediaIds, List<Integer> mediaTypes,
                        Integer visibility, List<Long> audienceUserIds) {
        Long uid = UserContext.requireUserId();
        boolean hasText = StringUtils.hasText(text);
        boolean hasMedia = mediaIds != null && !mediaIds.isEmpty();
        if (!hasText && !hasMedia) {
            throw new BizException(ErrorCode.MOMENT_CONTENT_INVALID);
        }
        if (hasText && text.length() > 1000) {
            throw new BizException(ErrorCode.MOMENT_CONTENT_INVALID, "正文不能超过 1000 字");
        }
        if (hasMedia) {
            if (mediaIds.size() > 9) {
                throw new BizException(ErrorCode.MOMENT_CONTENT_INVALID, "媒体数量超过上限");
            }
            if (mediaTypes == null || mediaTypes.size() != mediaIds.size()) {
                throw new BizException(ErrorCode.PARAM_ERROR);
            }
            long videoCount = mediaTypes.stream().filter(t -> t == MomentMedia.TYPE_VIDEO).count();
            if (videoCount > 1) {
                throw new BizException(ErrorCode.MOMENT_CONTENT_INVALID, "视频最多 1 个");
            }
        }
        int vis = visibility == null ? Moment.VISIBLE_PUBLIC : visibility;
        if (vis < Moment.VISIBLE_PUBLIC || vis > Moment.VISIBLE_EXCLUDE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "可见范围参数非法");
        }
        if ((vis == Moment.VISIBLE_INCLUDE || vis == Moment.VISIBLE_EXCLUDE)
                && (audienceUserIds == null || audienceUserIds.isEmpty())) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    vis == Moment.VISIBLE_INCLUDE ? "请选择可见的人" : "请选择不可见的人");
        }

        Moment moment = new Moment();
        moment.setAuthorId(uid);
        moment.setText(text);
        moment.setVisibility(vis);
        moment.setMomentStatus(Moment.STATUS_NORMAL);
        moment.setPublishTime(LocalDateTime.now());
        momentMapper.insert(moment);

        if (hasMedia) {
            for (int i = 0; i < mediaIds.size(); i++) {
                MomentMedia mm = new MomentMedia();
                mm.setMomentId(moment.getId());
                mm.setMediaId(mediaIds.get(i));
                mm.setMediaType(mediaTypes.get(i));
                mm.setSort(i);
                momentMediaMapper.insert(mm);
                // 动态媒体自动进入云盘：登记云文件（来源 3=动态附件），按同一存储路径引用
                registerToCloud(mediaIds.get(i));
            }
        }
        if (vis == Moment.VISIBLE_INCLUDE || vis == Moment.VISIBLE_EXCLUDE) {
            for (Long targetUid : audienceUserIds.stream().distinct().toList()) {
                MomentAudience row = new MomentAudience();
                row.setMomentId(moment.getId());
                row.setUserId(targetUid);
                row.setAudienceType(vis);
                momentAudienceMapper.insert(row);
            }
        }
        return moment.getId();
    }

    /**
     * 动态媒体自动存入云盘。
     * 直接复用 media_asset 的存储路径登记 cloud_file，不复制磁盘文件；
     * 同一媒体已登记过则跳过，避免重复占用配额。
     */
    private void registerToCloud(Long mediaId) {
        try {
            MediaAsset asset = mediaAssetMapper.selectById(mediaId);
            if (asset == null || !Objects.equals(asset.getAssetStatus(), MediaAsset.STATUS_AVAILABLE)) {
                return;
            }
            long exists = cloudFileService.countByStoragePath(asset.getStoragePath());
            if (exists > 0) {
                return;
            }
            cloudFileService.registerFile(asset.getFileName(), asset.getFileSize(), asset.getFileMd5(),
                    asset.getStoragePath(), CloudFile.SOURCE_MOMENT, null);
        } catch (RuntimeException e) {
            // 云盘登记失败不应阻断动态发布
            log.warn("动态媒体登记云盘失败 mediaId={}, err={}", mediaId, e.getMessage());
        }
    }

    @Override
    public List<Moment> list(Long beforeId, int limit) {
        return queryVisibleMoments(UserContext.requireUserId(), beforeId, limit);
    }

    @Override
    public List<MomentVO> listVo(Long beforeId, int limit) {
        Long uid = UserContext.requireUserId();
        return buildVos(queryVisibleMoments(uid, beforeId, limit));
    }

    /** 把动态实体批量装配成视图（作者资料 + 媒体 + 可见范围名单 + 互动统计） */
    private List<MomentVO> buildVos(List<Moment> moments) {
        if (moments.isEmpty()) {
            return List.of();
        }
        Long uid = UserContext.requireUserId();
        // 作者信息
        List<Long> authorIds = moments.stream().map(Moment::getAuthorId).distinct().toList();
        Map<Long, User> userMap = userMapper.selectBatchIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        // 媒体信息：moment_media 关联 media_asset
        List<Long> momentIds = moments.stream().map(Moment::getId).toList();
        List<MomentMedia> mediaRows = momentMediaMapper.selectList(new LambdaQueryWrapper<MomentMedia>()
                .in(MomentMedia::getMomentId, momentIds)
                .orderByAsc(MomentMedia::getSort)
                .orderByAsc(MomentMedia::getId));
        Map<Long, MediaAsset> assetMap = loadMediaAssets(mediaRows);
        Map<Long, List<MomentVO.MediaInfo>> mediaMap = new HashMap<>();
        for (MomentMedia row : mediaRows) {
            MediaAsset asset = assetMap.get(row.getMediaId());
            if (asset == null) {
                // 媒体记录缺失（已清理）时不再展示
                continue;
            }
            mediaMap.computeIfAbsent(row.getMomentId(), k -> new ArrayList<>())
                    .add(toMediaInfo(row, asset));
        }
        // 互动统计：点赞、评论、分享
        Map<Long, Long> likeCountMap = countByMoment(momentLikeMapper.selectMaps(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<MomentLike>()
                        .select("moment_id", "COUNT(*) AS cnt")
                        .in("moment_id", momentIds)
                        .groupBy("moment_id")));
        java.util.Set<Long> likedIds = momentLikeMapper.selectList(new LambdaQueryWrapper<MomentLike>()
                        .eq(MomentLike::getUserId, uid).in(MomentLike::getMomentId, momentIds))
                .stream().map(MomentLike::getMomentId).collect(Collectors.toSet());
        Map<Long, Long> commentCountMap = countByMoment(momentCommentMapper.selectMaps(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<MomentComment>()
                        .select("moment_id", "COUNT(*) AS cnt")
                        .in("moment_id", momentIds)
                        .eq("status", MomentComment.STATUS_NORMAL)
                        .groupBy("moment_id")));
        Map<Long, List<MomentVO.CommentInfo>> commentPreviewMap = loadCommentPreview(momentIds);
        Map<Long, Long> shareCountMap = countMomentShares(momentIds);

        List<MomentVO> result = new ArrayList<>(moments.size());
        Map<Long, List<Long>> audienceMap = loadAudience(moments);
        for (Moment m : moments) {
            User author = userMap.get(m.getAuthorId());
            result.add(MomentVO.builder()
                    .id(m.getId())
                    .authorId(m.getAuthorId())
                    .authorNickname(author == null ? "" : author.getNickname())
                    .authorAvatar(author == null ? null : author.getAvatar())
                    .text(m.getText())
                    .visibility(m.getVisibility() == null ? Moment.VISIBLE_PUBLIC : m.getVisibility())
                    .audienceUserIds(audienceMap.getOrDefault(m.getId(), List.of()))
                    .momentStatus(m.getMomentStatus())
                    .publishTime(toMillis(m.getPublishTime()))
                    .mediaList(mediaMap.getOrDefault(m.getId(), List.of()))
                    .liked(likedIds.contains(m.getId()))
                    .likeCount(likeCountMap.getOrDefault(m.getId(), 0L))
                    .commentCount(commentCountMap.getOrDefault(m.getId(), 0L))
                    .shareCount(shareCountMap.getOrDefault(m.getId(), 0L))
                    .comments(commentPreviewMap.getOrDefault(m.getId(), List.of()))
                    .build());
        }
        return result;
    }

    /** 分组统计结果（selectMaps 返回 moment_id / cnt）转 Map */
    private Map<Long, Long> countByMoment(List<Map<String, Object>> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("moment_id");
            Object cnt = row.get("cnt");
            if (id instanceof Number n && cnt instanceof Number c) {
                map.put(n.longValue(), c.longValue());
            }
        }
        return map;
    }

    /** 每条动态的最新 3 条评论（含昵称、头像、回复对象名称） */
    private Map<Long, List<MomentVO.CommentInfo>> loadCommentPreview(List<Long> momentIds) {
        List<MomentComment> rows = momentCommentMapper.selectList(new LambdaQueryWrapper<MomentComment>()
                .in(MomentComment::getMomentId, momentIds)
                .eq(MomentComment::getStatus, MomentComment.STATUS_NORMAL)
                .orderByDesc(MomentComment::getCreateTime)
                .orderByDesc(MomentComment::getId)
                .last("LIMIT " + Math.max(60, momentIds.size() * 6)));
        Map<Long, List<MomentVO.CommentInfo>> map = new HashMap<>();
        if (rows.isEmpty()) {
            return map;
        }
        Map<Long, User> userMap = loadUsers(rows);
        Map<Long, String> remarkMap = remarkMapOfCurrentUser();
        for (MomentComment row : rows) {
            List<MomentVO.CommentInfo> list = map.computeIfAbsent(row.getMomentId(), k -> new ArrayList<>());
            if (list.size() >= 3) {
                continue;
            }
            list.add(toCommentInfo(row, userMap, remarkMap));
        }
        // 卡片预览按时间正序展示更自然
        map.values().forEach(java.util.Collections::reverse);
        return map;
    }

    /** 分享次数：统计聊天中该动态的分享卡片消息数 */
    private Map<Long, Long> countMomentShares(List<Long> momentIds) {
        List<String> ids = momentIds.stream().map(String::valueOf).toList();
        List<Message> shares = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getMsgType, Message.TYPE_MOMENT)
                .in(Message::getContent, ids));
        Map<Long, Long> map = new HashMap<>();
        for (Message msg : shares) {
            try {
                long id = Long.parseLong(msg.getContent());
                map.merge(id, 1L, Long::sum);
            } catch (NumberFormatException ignored) {
                // 非动态ID的脏数据忽略
            }
        }
        return map;
    }

    private Map<Long, User> loadUsers(List<MomentComment> comments) {
        List<Long> ids = comments.stream()
                .flatMap(c -> java.util.stream.Stream.of(c.getUserId(), c.getReplyToUserId()))
                .filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
    }

    /** 当前用户的好友备注：friendId → remark（用于评论昵称展示） */
    private Map<Long, String> remarkMapOfCurrentUser() {
        Long uid = UserContext.requireUserId();
        Map<Long, String> map = new HashMap<>();
        for (Friend f : friendMapper.selectList(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, uid))) {
            if (StringUtils.hasText(f.getRemark())) {
                map.put(f.getFriendId(), f.getRemark());
            }
        }
        return map;
    }

    private MomentVO.CommentInfo toCommentInfo(MomentComment row, Map<Long, User> userMap,
                                               Map<Long, String> remarkMap) {
        User user = userMap.get(row.getUserId());
        User replyUser = row.getReplyToUserId() == null ? null : userMap.get(row.getReplyToUserId());
        String nickname = remarkMap.getOrDefault(row.getUserId(),
                user == null ? "" : user.getNickname());
        String replyName = row.getReplyToUserId() == null ? null
                : remarkMap.getOrDefault(row.getReplyToUserId(),
                replyUser == null ? "" : replyUser.getNickname());
        return MomentVO.CommentInfo.builder()
                .id(row.getId())
                .userId(row.getUserId())
                .nickname(nickname)
                .avatar(user == null ? null : user.getAvatar())
                .content(row.getContent())
                .replyToUserId(row.getReplyToUserId())
                .replyToName(replyName)
                .createTime(toMillis(row.getCreateTime()))
                .build();
    }

    /** 作者本人的动态列表（他人查看时按可见范围过滤） */
    @Override
    public List<MomentVO> listUserMoments(Long authorId, Long beforeId, int limit) {
        Long uid = UserContext.requireUserId();
        if (authorId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "缺少用户ID");
        }
        // 非本人主页同样严格限定 author_id；可见范围按公开/部分可见/不给谁看过滤
        List<Moment> moments = queryVisibleMomentsOfAuthor(uid, authorId, beforeId, limit);
        return buildVos(moments);
    }

    @Override
    public MomentVO getVo(Long id) {
        Moment moment = requireVisibleMoment(id);
        return buildVos(List.of(moment)).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateVisibility(Long id, Integer visibility, List<Long> audienceUserIds) {
        Long uid = UserContext.requireUserId();
        Moment moment = momentMapper.selectById(id);
        if (moment == null || Objects.equals(Moment.STATUS_DELETED, moment.getMomentStatus())) {
            throw new BizException(ErrorCode.MOMENT_NOT_FOUND);
        }
        if (!Objects.equals(moment.getAuthorId(), uid)) {
            throw new BizException(ErrorCode.MOMENT_NOT_AUTHOR);
        }
        int vis = visibility == null ? Moment.VISIBLE_PUBLIC : visibility;
        if (vis < Moment.VISIBLE_PUBLIC || vis > Moment.VISIBLE_EXCLUDE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "可见范围参数非法");
        }
        if ((vis == Moment.VISIBLE_INCLUDE || vis == Moment.VISIBLE_EXCLUDE)
                && (audienceUserIds == null || audienceUserIds.isEmpty())) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    vis == Moment.VISIBLE_INCLUDE ? "请选择可见的人" : "请选择不可见的人");
        }
        moment.setVisibility(vis);
        momentMapper.updateById(moment);
        // 重建可见名单
        momentAudienceMapper.delete(new LambdaQueryWrapper<MomentAudience>()
                .eq(MomentAudience::getMomentId, id));
        if (vis == Moment.VISIBLE_INCLUDE || vis == Moment.VISIBLE_EXCLUDE) {
            for (Long targetUid : audienceUserIds.stream().distinct().toList()) {
                MomentAudience row = new MomentAudience();
                row.setMomentId(id);
                row.setUserId(targetUid);
                row.setAudienceType(vis);
                momentAudienceMapper.insert(row);
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean toggleLike(Long momentId) {
        Long uid = UserContext.requireUserId();
        requireVisibleMoment(momentId);
        MomentLike existing = momentLikeMapper.selectOne(new LambdaQueryWrapper<MomentLike>()
                .eq(MomentLike::getMomentId, momentId)
                .eq(MomentLike::getUserId, uid)
                .last("LIMIT 1"));
        if (existing != null) {
            momentLikeMapper.deleteById(existing.getId());
            return false;
        }
        MomentLike row = new MomentLike();
        row.setMomentId(momentId);
        row.setUserId(uid);
        try {
            momentLikeMapper.insert(row);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发点赞：视为已点赞
        }
        return true;
    }

    @Override
    public List<MomentVO.CommentInfo> listComments(Long momentId, Long beforeId, int limit) {
        requireVisibleMoment(momentId);
        LambdaQueryWrapper<MomentComment> wrapper = new LambdaQueryWrapper<MomentComment>()
                .eq(MomentComment::getMomentId, momentId)
                .eq(MomentComment::getStatus, MomentComment.STATUS_NORMAL);
        if (beforeId != null) {
            wrapper.lt(MomentComment::getId, beforeId);
        }
        wrapper.orderByDesc(MomentComment::getId)
                .last("LIMIT " + Math.min(Math.max(limit, 1), 50));
        List<MomentComment> rows = momentCommentMapper.selectList(wrapper);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, User> userMap = loadUsers(rows);
        Map<Long, String> remarkMap = remarkMapOfCurrentUser();
        List<MomentVO.CommentInfo> result = new ArrayList<>(rows.size());
        // 倒序查出后反转为时间正序，聊天式评论阅读更顺
        for (int i = rows.size() - 1; i >= 0; i--) {
            result.add(toCommentInfo(rows.get(i), userMap, remarkMap));
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public MomentVO.CommentInfo addComment(Long momentId, String content, Long replyToUserId) {
        Long uid = UserContext.requireUserId();
        requireVisibleMoment(momentId);
        if (!StringUtils.hasText(content)) {
            throw new BizException(ErrorCode.MOMENT_COMMENT_INVALID, "评论内容不能为空");
        }
        String text = content.trim();
        if (text.length() > 500) {
            throw new BizException(ErrorCode.MOMENT_COMMENT_INVALID, "评论不能超过 500 字");
        }
        MomentComment row = new MomentComment();
        row.setMomentId(momentId);
        row.setUserId(uid);
        row.setContent(text);
        row.setReplyToUserId(replyToUserId);
        row.setStatus(MomentComment.STATUS_NORMAL);
        row.setCreateTime(LocalDateTime.now());
        momentCommentMapper.insert(row);
        Map<Long, User> userMap = loadUsers(List.of(row));
        return toCommentInfo(row, userMap, remarkMapOfCurrentUser());
    }

    /** 取当前用户可见的动态，否则抛「不存在或无权查看」 */
    private Moment requireVisibleMoment(Long id) {
        Long uid = UserContext.requireUserId();
        Moment moment = momentMapper.selectById(id);
        if (moment == null || Objects.equals(Moment.STATUS_DELETED, moment.getMomentStatus())) {
            throw new BizException(ErrorCode.MOMENT_NOT_FOUND);
        }
        if (!Objects.equals(uid, moment.getAuthorId()) && !canViewMoment(moment, uid)) {
            throw new BizException(ErrorCode.MOMENT_NOT_FOUND);
        }
        return moment;
    }

    /** 单条动态的可见性判断（按当前用户的可见/不可见名单） */
    private boolean canViewMoment(Moment moment, Long uid) {
        if (Objects.equals(moment.getAuthorId(), uid)) {
            return true;
        }
        int visibility = moment.getVisibility() == null ? Moment.VISIBLE_PUBLIC : moment.getVisibility();
        if (visibility == Moment.VISIBLE_PUBLIC) {
            return true;
        }
        if (visibility == Moment.VISIBLE_INCLUDE) {
            return momentAudienceMapper.selectCount(new LambdaQueryWrapper<MomentAudience>()
                    .eq(MomentAudience::getMomentId, moment.getId())
                    .eq(MomentAudience::getUserId, uid)
                    .eq(MomentAudience::getAudienceType, 3)) > 0;
        }
        if (visibility == Moment.VISIBLE_EXCLUDE) {
            return momentAudienceMapper.selectCount(new LambdaQueryWrapper<MomentAudience>()
                    .eq(MomentAudience::getMomentId, moment.getId())
                    .eq(MomentAudience::getUserId, uid)
                    .eq(MomentAudience::getAudienceType, 4)) == 0;
        }
        return false;
    }

    /** 名单加载：moment_id → 用户ID 列表 */
    private Map<Long, List<Long>> loadAudience(List<Moment> moments) {
        List<Long> momentIds = moments.stream()
                .filter(m -> Objects.equals(m.getVisibility(), Moment.VISIBLE_INCLUDE)
                        || Objects.equals(m.getVisibility(), Moment.VISIBLE_EXCLUDE))
                .map(Moment::getId).toList();
        if (momentIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Long>> map = new HashMap<>();
        for (MomentAudience row : momentAudienceMapper.selectList(
                new LambdaQueryWrapper<MomentAudience>().in(MomentAudience::getMomentId, momentIds))) {
            map.computeIfAbsent(row.getMomentId(), k -> new ArrayList<>()).add(row.getUserId());
        }
        return map;
    }

    /** 查询当前用户可见的动态（好友 + 本人），按发布时间倒序 */
    private List<Moment> queryVisibleMoments(Long uid, Long beforeId, int limit) {
        List<Long> friendIds = friendIdsOf(uid);
        LambdaQueryWrapper<Moment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Moment::getMomentStatus, Moment.STATUS_NORMAL);
        // 先限制作者范围（自己 + 好友），再在 Java 侧按可见范围过滤，避免复杂 OR SQL 漏条件
        wrapper.and(w -> {
            w.eq(Moment::getAuthorId, uid);
            if (!friendIds.isEmpty()) {
                w.or().in(Moment::getAuthorId, friendIds);
            }
        });
        if (beforeId != null) {
            wrapper.lt(Moment::getId, beforeId);
        }
        int fetch = Math.min(Math.max(limit * 5, limit), 200);
        wrapper.orderByDesc(Moment::getPublishTime)
                .orderByDesc(Moment::getId)
                .last("LIMIT " + fetch);
        List<Moment> rows = momentMapper.selectList(wrapper);
        return rows.stream()
                .filter(m -> canViewMoment(m, uid))
                .limit(Math.min(limit, 50))
                .toList();
    }

    /** 查询指定用户对当前登录用户可见的动态 */
    private List<Moment> queryVisibleMomentsOfAuthor(Long uid, Long authorId, Long beforeId, int limit) {
        LambdaQueryWrapper<Moment> wrapper = new LambdaQueryWrapper<>();
        // 作者条件必须显式存在，不能混入查看者自己的动态
        wrapper.eq(Moment::getAuthorId, authorId)
                .eq(Moment::getMomentStatus, Moment.STATUS_NORMAL);
        if (beforeId != null) {
            wrapper.lt(Moment::getId, beforeId);
        }
        wrapper.orderByDesc(Moment::getPublishTime)
                .orderByDesc(Moment::getId);
        // 多取候选行再按可见范围过滤：避免「私密动态」挤占分页名额，出现明明有公开动态却看不到的问题
        int fetch = Math.min(Math.max(limit * 5, limit), 200);
        wrapper.last("LIMIT " + fetch);
        List<Moment> rows = momentMapper.selectList(wrapper);
        if (Objects.equals(uid, authorId)) {
            return rows.stream().limit(Math.min(limit, 50)).toList();
        }
        return rows.stream()
                .filter(m -> canViewMoment(m, uid))
                .limit(Math.min(limit, 50))
                .toList();
    }

    private List<Long> friendIdsOf(Long uid) {
        return friendMapper.selectList(new LambdaQueryWrapper<Friend>()
                        .eq(Friend::getUserId, uid)).stream()
                .map(Friend::getFriendId).toList();
    }

    private Map<Long, MediaAsset> loadMediaAssets(List<MomentMedia> mediaRows) {
        if (mediaRows.isEmpty()) {
            return Map.of();
        }
        List<Long> mediaIds = mediaRows.stream().map(MomentMedia::getMediaId).distinct().toList();
        return mediaAssetMapper.selectBatchIds(mediaIds).stream()
                .collect(Collectors.toMap(MediaAsset::getId, a -> a));
    }

    /** 动态媒体项：fileUuid 为 media_asset.file_uuid（前端据此拼接鉴权下载地址） */
    private MomentVO.MediaInfo toMediaInfo(MomentMedia row, MediaAsset asset) {
        return MomentVO.MediaInfo.builder()
                .mediaId(row.getMediaId())
                .mediaType(row.getMediaType())
                .fileUuid(asset.getFileUuid())
                .fileId(asset.getFileUuid())
                .fileName(asset.getFileName())
                .mimeType(asset.getMimeType())
                .url("/api/v1/media/" + asset.getFileUuid() + "/download")
                .build();
    }

    private Long toMillis(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Long uid = UserContext.requireUserId();
        Moment moment = momentMapper.selectById(id);
        if (moment == null || Objects.equals(Moment.STATUS_DELETED, moment.getMomentStatus())) {
            throw new BizException(ErrorCode.MOMENT_NOT_FOUND);
        }
        if (!Objects.equals(moment.getAuthorId(), uid)) {
            throw new BizException(ErrorCode.MOMENT_NOT_AUTHOR);
        }
        moment.setMomentStatus(Moment.STATUS_DELETED);
        momentMapper.updateById(moment);
        // 可见范围名单一并清理
        momentAudienceMapper.delete(new LambdaQueryWrapper<MomentAudience>()
                .eq(MomentAudience::getMomentId, id));
        // 清理关联媒体，避免媒体残留且仍可按 uuid 下载（spec 5.6.1.5）
        cleanupMomentMedia(id);
    }

    /**
     * 清理动态媒体：moment_media 表无状态列，直接删除关联行即视为失效；
     * media_asset 置为失效并尽力删除磁盘文件（被其它记录引用时保留文件）。
     */
    private void cleanupMomentMedia(Long momentId) {
        List<MomentMedia> medias = momentMediaMapper.selectList(new LambdaQueryWrapper<MomentMedia>()
                .eq(MomentMedia::getMomentId, momentId));
        if (medias.isEmpty()) {
            return;
        }
        for (MomentMedia mm : medias) {
            invalidateMediaAsset(mm.getMediaId(), momentId);
        }
        momentMediaMapper.delete(new LambdaQueryWrapper<MomentMedia>()
                .eq(MomentMedia::getMomentId, momentId));
    }

    /** 媒体失效：置 asset_status=失败；无其它有效引用时删除磁盘文件 */
    private void invalidateMediaAsset(Long mediaId, Long excludeMomentId) {
        if (mediaId == null) {
            return;
        }
        MediaAsset asset = mediaAssetMapper.selectById(mediaId);
        if (asset == null) {
            return;
        }
        // 仍被其它有效记录引用时只置失效，不删除文件
        boolean referenced = isMediaAssetReferenced(mediaId, excludeMomentId);
        if (!Objects.equals(MediaAsset.STATUS_FAILED, asset.getAssetStatus())) {
            asset.setAssetStatus(MediaAsset.STATUS_FAILED);
            mediaAssetMapper.updateById(asset);
        }
        if (!referenced) {
            deleteFileQuietly(asset.getStoragePath());
        }
    }

    /** 是否仍被其它有效记录引用（其它动态或聊天消息） */
    private boolean isMediaAssetReferenced(Long mediaId, Long excludeMomentId) {
        List<MomentMedia> refs = momentMediaMapper.selectList(new LambdaQueryWrapper<MomentMedia>()
                .eq(MomentMedia::getMediaId, mediaId)
                .ne(excludeMomentId != null, MomentMedia::getMomentId, excludeMomentId));
        for (MomentMedia ref : refs) {
            Moment m = momentMapper.selectById(ref.getMomentId());
            if (m != null && Objects.equals(Moment.STATUS_NORMAL, m.getMomentStatus())) {
                return true;
            }
        }
        return messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .eq(Message::getMediaId, mediaId)) > 0;
    }

    /** 尽力删除磁盘文件，失败不影响删除主流程 */
    private void deleteFileQuietly(String storagePath) {
        if (!StringUtils.hasText(storagePath)) {
            return;
        }
        try {
            Path path = Paths.get(storagePath);
            Files.deleteIfExists(path);
        } catch (IOException | RuntimeException e) {
            log.warn("删除动态媒体文件失败 path={}, err={}", storagePath, e.getMessage());
        }
    }
}