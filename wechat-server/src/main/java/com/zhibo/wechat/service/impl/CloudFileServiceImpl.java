package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.entity.CloudFile;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.User;
import com.zhibo.wechat.mapper.CloudFileMapper;
import com.zhibo.wechat.mapper.MediaAssetMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.UserMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.ChatGroupService;
import com.zhibo.wechat.service.CloudFileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 云端文件服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CloudFileServiceImpl implements CloudFileService {

    private final CloudFileMapper cloudFileMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final MediaAssetMapper mediaAssetMapper;
    private final ChatGroupService chatGroupService;

    @Value("${wechat.file.user-quota-mb:1024}")
    private long quotaMb;

    @Value("${wechat.file.upload-dir:./uploads}")
    private String uploadDir;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long registerFile(String fileName, Long fileSize, String fileMd5, String storagePath) {
        return doRegister(fileName, fileSize, fileMd5, storagePath, CloudFile.SOURCE_UPLOAD, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long registerFile(String fileName, Long fileSize, String fileMd5, String storagePath,
                              Integer sourceType, Long sourceMsgId) {
        return doRegister(fileName, fileSize, fileMd5, storagePath, sourceType, sourceMsgId);
    }

    @Override
    public long countByStoragePath(String storagePath) {
        if (storagePath == null || storagePath.isEmpty()) {
            return 0L;
        }
        Long uid = UserContext.requireUserId();
        Long count = cloudFileMapper.selectCount(new LambdaQueryWrapper<CloudFile>()
                .eq(CloudFile::getOwnerId, uid)
                .eq(CloudFile::getStoragePath, storagePath));
        return count == null ? 0L : count;
    }

    /**
     * 登记云端文件：cloud_file 入库与配额累加在同一事务内（spec 5.7.1.2 / 5.7.1.7）
     */
    private Long doRegister(String fileName, Long fileSize, String fileMd5, String storagePath,
                            Integer sourceType, Long sourceMsgId) {
        Long uid = UserContext.requireUserId();
        long size = fileSize == null ? 0L : fileSize;
        // 配额条件更新：空间不足直接失败，避免并发超卖
        increaseQuota(uid, size);
        CloudFile cf = new CloudFile();
        cf.setOwnerId(uid);
        cf.setFileName(fileName);
        cf.setFileSize(size);
        cf.setFileMd5(fileMd5);
        cf.setStoragePath(storagePath);
        cf.setFileStatus(CloudFile.STATUS_AVAILABLE);
        cf.setSourceType(sourceType == null ? CloudFile.SOURCE_UPLOAD : sourceType);
        cf.setSourceMsgId(sourceMsgId);
        cf.setUploadTime(LocalDateTime.now());
        cloudFileMapper.insert(cf);
        return cf.getId();
    }

    @Override
    public List<CloudFile> list(Long beforeId, int limit) {
        Long uid = UserContext.requireUserId();
        LambdaQueryWrapper<CloudFile> wrapper = new LambdaQueryWrapper<CloudFile>()
                .eq(CloudFile::getOwnerId, uid)
                .eq(CloudFile::getFileStatus, CloudFile.STATUS_AVAILABLE);
        if (beforeId != null) {
            wrapper.lt(CloudFile::getId, beforeId);
        }
        wrapper.orderByDesc(CloudFile::getId).last("LIMIT " + Math.min(limit, 100));
        return cloudFileMapper.selectList(wrapper);
    }

    @Override
    public Map<String, Long> quota() {
        Long uid = UserContext.requireUserId();
        User user = userMapper.selectById(uid);
        Map<String, Long> map = new HashMap<>();
        map.put("used", user == null || user.getCloudUsedBytes() == null ? 0L : user.getCloudUsedBytes());
        map.put("total", quotaMb * 1024 * 1024);
        return map;
    }

    @Override
    public void assertQuotaAvailable(long fileSize) {
        Long uid = UserContext.requireUserId();
        User user = userMapper.selectById(uid);
        if (user == null) {
            throw new BizException(ErrorCode.USER_NOT_FOUND);
        }
        long used = user.getCloudUsedBytes() == null ? 0L : user.getCloudUsedBytes();
        long totalBytes = quotaMb * 1024 * 1024;
        if (used + fileSize > totalBytes) {
            throw new BizException(ErrorCode.CLOUD_QUOTA_NOT_ENOUGH);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long saveFromChat(Long messageId) {
        Long uid = UserContext.requireUserId();
        Message msg = messageMapper.selectById(messageId);
        if (msg == null) {
            throw new BizException(ErrorCode.MSG_CONTENT_INVALID, "该消息不存在");
        }
        if (msg.getMediaId() == null) {
            throw new BizException(ErrorCode.MSG_CONTENT_INVALID, "该消息不含文件");
        }
        // 权限校验：消息收发方或在群成员才可转存（spec 5.7.1.3）
        if (!canAccessMessage(uid, msg)) {
            throw new BizException(ErrorCode.MEDIA_FORBIDDEN, "您无权转存该聊天文件");
        }
        MediaAsset asset = mediaAssetMapper.selectById(msg.getMediaId());
        if (asset == null) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }
        if (!Objects.equals(MediaAsset.STATUS_AVAILABLE, asset.getAssetStatus())) {
            throw new BizException(ErrorCode.MSG_MEDIA_NOT_READY);
        }
        Path source = Paths.get(asset.getStoragePath());
        if (!Files.exists(source)) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND, "文件已不可用");
        }
        // 复制物理文件到云盘目录：原文件保留，删除云盘文件不影响聊天记录（spec 5.7.1.6）
        String fileName = MediaStorageLayout.sanitizeFileName(asset.getFileName());
        String uuid = UUID.randomUUID().toString();
        long size;
        Path target;
        try {
            size = Files.size(source);
            // 配额预校验，空间不足时不落盘（spec 5.7.3.2）
            assertQuotaAvailable(size);
            Path dir = MediaStorageLayout.bizDir(uploadDir, MediaAsset.BIZ_CLOUD, uid);
            Files.createDirectories(dir);
            target = dir.resolve(uuid + MediaStorageLayout.extensionOf(fileName));
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("聊天文件转存复制失败 messageId={}, err={}", messageId, e.getMessage());
            throw new BizException(ErrorCode.SYSTEM_ERROR, "转存失败，请稍后重试");
        }
        try {
            return doRegister(fileName, size, asset.getFileMd5(),
                    target.toAbsolutePath().toString(), CloudFile.SOURCE_CHAT, messageId);
        } catch (RuntimeException e) {
            // 入库失败时清理已复制文件，避免占用空间
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
                // 残留文件由清理任务兜底
            }
            throw e;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Long uid = UserContext.requireUserId();
        CloudFile cf = cloudFileMapper.selectById(id);
        if (cf == null || !Objects.equals(cf.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.CLOUD_FILE_NOT_FOUND);
        }
        // 先删 DB 访问入口
        cloudFileMapper.deleteById(id);
        // 释放配额
        decreaseQuota(uid, cf.getFileSize() == null ? 0L : cf.getFileSize());
        // 后删物理文件（失败由定时任务清理）
        try {
            Files.deleteIfExists(Paths.get(cf.getStoragePath()));
        } catch (IOException e) {
            log.warn("删除物理文件失败 path={}, err={}", cf.getStoragePath(), e.getMessage());
        }
    }

    @Override
    public CloudFile getForDownload(Long id) {
        Long uid = UserContext.requireUserId();
        CloudFile cf = cloudFileMapper.selectById(id);
        if (cf == null || !Objects.equals(cf.getOwnerId(), uid)
                || !Objects.equals(CloudFile.STATUS_AVAILABLE, cf.getFileStatus())) {
            throw new BizException(ErrorCode.CLOUD_FILE_NOT_FOUND);
        }
        return cf;
    }

    /**
     * 消息访问权：收发双方或在群成员
     */
    private boolean canAccessMessage(Long uid, Message msg) {
        if (Objects.equals(msg.getSenderId(), uid) || Objects.equals(msg.getReceiverId(), uid)) {
            return true;
        }
        return msg.getGroupId() != null && chatGroupService.isMember(uid, msg.getGroupId());
    }

    /**
     * 配额累加：条件更新，剩余空间不足时更新 0 行并抛业务异常（避免并发超卖）
     */
    private void increaseQuota(Long uid, long delta) {
        if (delta <= 0) {
            return;
        }
        long totalBytes = quotaMb * 1024 * 1024;
        int rows = userMapper.update(null, Wrappers.<User>lambdaUpdate()
                .eq(User::getId, uid)
                .apply("cloud_used_bytes + " + delta + " <= " + totalBytes)
                .setSql("cloud_used_bytes = cloud_used_bytes + " + delta));
        if (rows <= 0) {
            throw new BizException(ErrorCode.CLOUD_QUOTA_NOT_ENOUGH);
        }
    }

    /**
     * 配额释放：原子递减，最低为 0
     */
    private void decreaseQuota(Long uid, long delta) {
        if (delta <= 0) {
            return;
        }
        userMapper.update(null, Wrappers.<User>lambdaUpdate()
                .eq(User::getId, uid)
                .setSql("cloud_used_bytes = GREATEST(cloud_used_bytes - " + delta + ", 0)"));
    }
}
