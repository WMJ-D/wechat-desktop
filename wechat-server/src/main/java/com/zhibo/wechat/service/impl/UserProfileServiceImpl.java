package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.dto.moment.MomentVO;
import com.zhibo.wechat.dto.user.ProfileUpdateRequest;
import com.zhibo.wechat.dto.user.UserCardVO;
import com.zhibo.wechat.dto.user.UserProfileVO;
import com.zhibo.wechat.entity.ChatGroup;
import com.zhibo.wechat.entity.Friend;
import com.zhibo.wechat.entity.GroupMember;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.ChatGroupMapper;
import com.zhibo.wechat.mapper.FriendMapper;
import com.zhibo.wechat.mapper.GroupMemberMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.service.FileStorageService;
import com.zhibo.wechat.service.MomentService;
import com.zhibo.wechat.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 用户资料服务实现
 * <p>手机号绑定按用户明确要求：不需要验证码，只做格式校验与唯一性判重。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserProfileServiceImpl implements UserProfileService {

    /** 中国大陆手机号格式 */
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    /** 头像允许的图片扩展名 */
    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp");

    /** 头像大小上限：5MB */
    private static final long MAX_AVATAR_SIZE = 5L * 1024 * 1024;

    private final UserMapper userMapper;
    private final FriendMapper friendMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final ChatGroupMapper chatGroupMapper;
    private final MomentService momentService;
    private final FileStorageService fileStorageService;

    /** 公开资源的外部可访问前缀；为空时按 http://localhost:{port}/api/v1 推导 */
    @Value("${wechat.media.public-base-url:}")
    private String publicBaseUrl;

    @Value("${server.port:8080}")
    private int serverPort;

    @Override
    public UserProfileVO profile(Long userId) {
        User user = requireUser(userId);
        return toVO(user);
    }

    @Override
    public UserCardVO card(Long currentUserId, Long targetUserId) {
        User target = requireUser(targetUserId);
        boolean self = Objects.equals(currentUserId, targetUserId);

        Friend relation = friendMapper.selectOne(new LambdaQueryWrapper<Friend>()
                .eq(Friend::getUserId, currentUserId)
                .eq(Friend::getFriendId, targetUserId)
                .last("LIMIT 1"));
        boolean friend = relation != null;

        // 共同群聊：双方都在群里的群
        List<Long> myGroups = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                        .eq(GroupMember::getUserId, currentUserId)
                        .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN))
                .stream().map(GroupMember::getGroupId).toList();
        List<String> commonGroups = new ArrayList<>();
        if (!myGroups.isEmpty()) {
            List<Long> targetGroups = groupMemberMapper.selectList(new LambdaQueryWrapper<GroupMember>()
                            .eq(GroupMember::getUserId, targetUserId)
                            .eq(GroupMember::getMemberStatus, GroupMember.STATUS_IN)
                            .in(GroupMember::getGroupId, myGroups))
                    .stream().map(GroupMember::getGroupId).toList();
            if (!targetGroups.isEmpty()) {
                commonGroups = chatGroupMapper.selectBatchIds(targetGroups).stream()
                        .map(ChatGroup::getName)
                        .filter(Objects::nonNull)
                        .toList();
            }
        }

        // 当前查看者可见的动态缩略图（最多展示 3 张，数量按可见动态统计）
        List<String> thumbs = new ArrayList<>();
        int momentCount = 0;
        try {
            List<MomentVO> moments = momentService.listUserMoments(targetUserId, null, 50);
            momentCount = moments.size();
            for (MomentVO moment : moments) {
                if (thumbs.size() >= 3 || moment.getMediaList() == null) {
                    continue;
                }
                moment.getMediaList().stream()
                        .filter(m -> Objects.equals(m.getMediaType(), 1) && m.getUrl() != null)
                        .findFirst()
                        .ifPresent(m -> thumbs.add(m.getUrl()));
            }
        } catch (BizException ignored) {
            // 无权查看动态时资料卡照常展示
        }

        String phone = target.getPhone();
        if (StringUtils.hasText(phone) && !friend && !self) {
            phone = phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
        }

        return UserCardVO.builder()
                .userId(target.getId())
                .account(target.getAccount())
                .nickname(target.getNickname())
                .avatar(target.getAvatar())
                .phone(phone)
                .remark(friend ? relation.getRemark() : null)
                .friend(friend)
                .self(self)
                .commonGroups(commonGroups)
                .commonGroupCount(commonGroups.size())
                .momentCount(momentCount)
                .momentThumbs(thumbs)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserProfileVO update(Long userId, ProfileUpdateRequest req) {
        User user = requireUser(userId);

        boolean hasNickname = req.getNickname() != null;
        boolean hasPhone = req.getPhone() != null;
        if (!hasNickname && !hasPhone) {
            throw new BizException(ErrorCode.PROFILE_EMPTY, "昵称与手机号不能同时为空");
        }

        LambdaUpdateWrapper<User> update = new LambdaUpdateWrapper<User>().eq(User::getId, userId);

        if (hasNickname) {
            String nickname = req.getNickname().trim();
            if (nickname.isEmpty() || nickname.length() > 20) {
                throw new BizException(ErrorCode.NICKNAME_INVALID);
            }
            user.setNickname(nickname);
            update.set(User::getNickname, nickname);
        }

        if (hasPhone) {
            String phone = req.getPhone().trim();
            if (phone.isEmpty()) {
                // 空字符串 = 解绑
                user.setPhone(null);
                update.set(User::getPhone, null);
            } else {
                if (!PHONE_PATTERN.matcher(phone).matches()) {
                    throw new BizException(ErrorCode.PHONE_FORMAT_INVALID);
                }
                // 判重：该手机号不能已被其他用户绑定；与本人相同视为幂等，不报错
                Long bound = userMapper.selectCount(new LambdaQueryWrapper<User>()
                        .eq(User::getPhone, phone)
                        .ne(User::getId, userId));
                if (bound != null && bound > 0) {
                    throw new BizException(ErrorCode.PHONE_ALREADY_BOUND);
                }
                user.setPhone(phone);
                update.set(User::getPhone, phone);
            }
        }

        update.set(User::getUpdateTime, LocalDateTime.now());
        userMapper.update(null, update);
        log.info("用户资料更新 userId={}, nicknameChanged={}, phoneChanged={}",
                userId, hasNickname, hasPhone);
        return toVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String uploadAvatar(Long userId, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.AVATAR_TYPE_INVALID, "头像文件不能为空");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new BizException(ErrorCode.AVATAR_TOO_LARGE);
        }
        if (!isImage(file)) {
            throw new BizException(ErrorCode.AVATAR_TYPE_INVALID);
        }

        // bizType=4 表示头像（1聊天媒体 2云文件 3动态媒体 4头像）
        FileStorageService.SaveResult saved =
                fileStorageService.saveDirect(userId, MediaAsset.BIZ_AVATAR, file);
        String avatarUrl = avatarUrl(saved.fileUuid());

        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatar, avatarUrl)
                .set(User::getUpdateTime, LocalDateTime.now()));
        log.info("用户头像更新 userId={}, fileUuid={}", userId, saved.fileUuid());
        return avatarUrl;
    }

    // ==================== 内部方法 ====================

    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.USER_NOT_FOUND);
        }
        return user;
    }

    private UserProfileVO toVO(User user) {
        return UserProfileVO.builder()
                .userId(user.getId())
                .account(user.getAccount())
                .nickname(user.getNickname())
                .avatar(user.getAvatar())
                .phone(user.getPhone())
                .createTime(user.getCreateTime() == null ? null
                        : user.getCreateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
                .build();
    }

    /** 头像可访问URL：{publicBase}/media/{fileUuid}/avatar */
    private String avatarUrl(String fileUuid) {
        String base = StringUtils.hasText(publicBaseUrl) ? publicBaseUrl.trim() : "";
        if (base.isEmpty()) {
            base = "http://localhost:" + serverPort + "/api/v1";
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/media/" + fileUuid + "/avatar";
    }

    /** 头像必须是图片：按 mimeType 或扩展名判定 */
    private boolean isImage(MultipartFile file) {
        String mime = file.getContentType();
        if (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/")) {
            return true;
        }
        String name = file.getOriginalFilename();
        if (name == null) {
            return false;
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return false;
        }
        return IMAGE_EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
