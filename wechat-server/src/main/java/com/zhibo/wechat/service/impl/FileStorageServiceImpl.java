package com.zhibo.wechat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.BizException;
import com.zhibo.wechat.common.ErrorCode;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.entity.Message;
import com.zhibo.wechat.entity.Moment;
import com.zhibo.wechat.entity.MomentMedia;
import com.zhibo.wechat.entity.UploadSession;
import com.zhibo.wechat.mapper.MediaAssetMapper;
import com.zhibo.wechat.mapper.MessageMapper;
import com.zhibo.wechat.mapper.MomentMapper;
import com.zhibo.wechat.mapper.MomentMediaMapper;
import com.zhibo.wechat.mapper.UploadSessionMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.ChatGroupService;
import com.zhibo.wechat.service.CloudFileService;
import com.zhibo.wechat.service.FileStorageService;
import com.zhibo.wechat.service.FriendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 文件存储服务实现（本地磁盘）
 * 存储路径：{uploadDir}/biz_{bizType}/{yyyyMM}/{ownerId}/{uuid}.{ext}
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileStorageServiceImpl implements FileStorageService {

    private final MediaAssetMapper mediaAssetMapper;
    private final UploadSessionMapper uploadSessionMapper;
    private final MessageMapper messageMapper;
    private final MomentMapper momentMapper;
    private final MomentMediaMapper momentMediaMapper;
    private final CloudFileService cloudFileService;
    private final ChatGroupService chatGroupService;
    private final FriendService friendService;

    @Value("${wechat.file.upload-dir:./uploads}")
    private String uploadDir;

    @Value("${wechat.file.max-size-mb:100}")
    private long maxSizeMb;

    @Value("${wechat.file.chunk-size-mb:4}")
    private int chunkSizeMb;

    @Value("${wechat.file.upload-session-expire-hours:24}")
    private int sessionExpireHours;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UploadSessionInfo initUpload(Long ownerId, int bizType, String fileName,
                                         long fileSize, String md5) throws IOException {
        if (fileSize <= 0) {
            throw new BizException(ErrorCode.CLOUD_FILE_EMPTY);
        }
        if (fileSize > maxSizeMb * 1024 * 1024) {
            throw new BizException(ErrorCode.CLOUD_FILE_TOO_LARGE);
        }
        String uploadId = UUID.randomUUID().toString();
        int chunkSize = chunkSizeMb * 1024 * 1024;
        int totalChunks = (int) Math.ceil((double) fileSize / chunkSize);

        // 创建分片暂存目录
        Path chunkDir = Paths.get(uploadDir, "_chunks", uploadId);
        Files.createDirectories(chunkDir);

        // 落库上传会话：合并阶段需要 owner/文件名/大小/MD5 才能写 media_asset
        UploadSession session = new UploadSession();
        session.setUploadId(uploadId);
        session.setOwnerId(ownerId);
        session.setBizType(bizType);
        session.setFileName(MediaStorageLayout.sanitizeFileName(fileName));
        session.setFileSize(fileSize);
        session.setFileMd5(StringUtils.hasText(md5) ? md5.trim() : null);
        session.setChunkSize(chunkSize);
        session.setTotalChunks(totalChunks);
        session.setSessionStatus(UploadSession.STATUS_UPLOADING);
        session.setExpireTime(LocalDateTime.now().plusHours(sessionExpireHours));
        uploadSessionMapper.insert(session);

        log.info("初始化分片上传 uploadId={}, fileName={}, size={}, chunks={}, bizType={}",
                uploadId, fileName, fileSize, totalChunks, bizType);
        return new UploadSessionInfo(uploadId, chunkSize, totalChunks);
    }

    @Override
    public void uploadChunk(String uploadId, int chunkIndex, MultipartFile chunk) throws IOException {
        if (!StringUtils.hasText(uploadId) || chunkIndex < 0) {
            throw new BizException(ErrorCode.PARAM_ERROR);
        }
        UploadSession session = requireOwnedSession(uploadId);
        Path chunkDir = Paths.get(uploadDir, "_chunks", uploadId);
        if (!Files.exists(chunkDir)) {
            throw new BizException(ErrorCode.CLOUD_UPLOAD_SESSION_INVALID);
        }
        Path chunkFile = chunkDir.resolve("chunk_" + chunkIndex);
        chunk.transferTo(chunkFile.toAbsolutePath().toFile());

        // 记录已收分片，便于排查断点续传
        Set<Integer> received = parseReceivedChunks(session.getReceivedChunks());
        received.add(chunkIndex);
        session.setReceivedChunks(received.stream().sorted()
                .map(String::valueOf).collect(Collectors.joining(",")));
        uploadSessionMapper.updateById(session);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CompleteResult completeUpload(String uploadId) throws IOException {
        UploadSession session = requireOwnedSession(uploadId);
        int bizType = session.getBizType() == null ? MediaAsset.BIZ_CHAT : session.getBizType();
        long ownerId = session.getOwnerId();

        // 云盘上传先校验配额，避免合并落盘后才发现空间不足（spec 5.7.3.2）
        if (bizType == MediaAsset.BIZ_CLOUD) {
            cloudFileService.assertQuotaAvailable(session.getFileSize() == null ? 0L : session.getFileSize());
        }

        Path chunkDir = Paths.get(uploadDir, "_chunks", uploadId);
        if (!Files.exists(chunkDir)) {
            throw new BizException(ErrorCode.CLOUD_UPLOAD_SESSION_INVALID);
        }
        String fileName = MediaStorageLayout.sanitizeFileName(session.getFileName());
        String fileUuid = UUID.randomUUID().toString();
        Path dir = MediaStorageLayout.bizDir(uploadDir, bizType, ownerId);
        Files.createDirectories(dir);
        Path target = dir.resolve(fileUuid + MediaStorageLayout.extensionOf(fileName));

        try {
            // 按索引合并
            byte[] buffer = new byte[8192];
            try (var out = Files.newOutputStream(target,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
                int idx = 0;
                while (true) {
                    Path chunk = chunkDir.resolve("chunk_" + idx);
                    if (!Files.exists(chunk)) break;
                    try (InputStream in = Files.newInputStream(chunk)) {
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            out.write(buffer, 0, read);
                        }
                    }
                    idx++;
                }
            }
            // 校验声明的大小与 MD5
            long size = Files.size(target);
            String md5 = md5Of(target);
            if (session.getFileSize() != null && session.getFileSize() != size) {
                throw new BizException(ErrorCode.CLOUD_FILE_MD5_MISMATCH, "文件大小与声明不一致");
            }
            if (StringUtils.hasText(session.getFileMd5())
                    && !session.getFileMd5().equalsIgnoreCase(md5)) {
                throw new BizException(ErrorCode.CLOUD_FILE_MD5_MISMATCH);
            }

            // 写入 media_asset：消息发送时按 file_uuid 查这张表
            MediaAsset asset = new MediaAsset();
            asset.setFileUuid(fileUuid);
            asset.setOwnerId(ownerId);
            asset.setFileName(fileName);
            asset.setFileSize(size);
            asset.setFileMd5(md5);
            asset.setMimeType(probeContentType(target));
            asset.setStoragePath(target.toAbsolutePath().toString());
            asset.setAssetStatus(MediaAsset.STATUS_AVAILABLE);
            mediaAssetMapper.insert(asset);

            Long cloudFileId = null;
            if (bizType == MediaAsset.BIZ_CLOUD) {
                cloudFileId = cloudFileService.registerFile(fileName, size, md5, asset.getStoragePath());
            }

            session.setSessionStatus(UploadSession.STATUS_COMPLETED);
            session.setStoragePath(asset.getStoragePath());
            uploadSessionMapper.updateById(session);

            // 清理分片
            deleteDirectoryRecursively(chunkDir);
            log.info("分片合并完成 fileUuid={}, size={}, md5={}, mediaId={}, cloudFileId={}",
                    fileUuid, size, md5, asset.getId(), cloudFileId);
            return new CompleteResult(fileUuid, size, md5, asset.getId(), cloudFileId);
        } catch (IOException | RuntimeException e) {
            // 入库失败时删除已合并文件，避免残留占用空间
            deleteQuietly(target);
            throw e;
        }
    }

    @Override
    public String resolveDownloadPath(Long requestUserId, String fileUuid) {
        MediaAsset asset = mediaAssetMapper.selectOne(
                new LambdaQueryWrapper<MediaAsset>()
                        .eq(MediaAsset::getFileUuid, fileUuid).last("LIMIT 1"));
        if (asset == null || !Objects.equals(MediaAsset.STATUS_AVAILABLE, asset.getAssetStatus())) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }
        fillBizType(asset);
        // 归属校验：上传者本人 / 消息收发方 / 群成员 / 动态作者及其好友（spec 4.3.4）
        if (requestUserId == null || !hasMediaAccess(requestUserId, asset)) {
            throw new BizException(ErrorCode.MEDIA_FORBIDDEN);
        }
        return asset.getStoragePath();
    }

    @Override
    public String resolveAvatarPath(String fileUuid) {
        MediaAsset asset = mediaAssetMapper.selectOne(
                new LambdaQueryWrapper<MediaAsset>()
                        .eq(MediaAsset::getFileUuid, fileUuid).last("LIMIT 1"));
        if (asset == null || !Objects.equals(MediaAsset.STATUS_AVAILABLE, asset.getAssetStatus())) {
            throw new BizException(ErrorCode.MEDIA_NOT_FOUND);
        }
        fillBizType(asset);
        // 头像公开可读（好友互相可见），但只放开头像类型，其余媒体仍需鉴权（spec 4.3.4）
        if (asset.getBizType() == null || asset.getBizType() != MediaAsset.BIZ_AVATAR) {
            throw new BizException(ErrorCode.MEDIA_FORBIDDEN);
        }
        return asset.getStoragePath();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SaveResult saveDirect(Long ownerId, int bizType, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.CLOUD_FILE_EMPTY);
        }
        if (file.getSize() > maxSizeMb * 1024 * 1024) {
            throw new BizException(ErrorCode.CLOUD_FILE_TOO_LARGE);
        }
        // 云盘上传先校验配额，避免文件落盘后才发现空间不足（spec 5.7.3.2）
        if (bizType == MediaAsset.BIZ_CLOUD) {
            cloudFileService.assertQuotaAvailable(file.getSize());
        }
        // 先去路径穿越再 cleanPath，避免恶意文件名触发 IllegalArgumentException
        String fileName = StringUtils.cleanPath(
                MediaStorageLayout.sanitizeFileName(file.getOriginalFilename()));
        String uuid = UUID.randomUUID().toString();
        Path dir = MediaStorageLayout.bizDir(uploadDir, bizType, ownerId);
        Files.createDirectories(dir);
        Path target = dir.resolve(uuid + MediaStorageLayout.extensionOf(fileName));

        try {
            file.transferTo(target.toAbsolutePath().toFile());
            long size = Files.size(target);
            String md5 = md5Of(target);

            // 写入 media_asset 记录
            MediaAsset asset = new MediaAsset();
            asset.setFileUuid(uuid);
            asset.setOwnerId(ownerId);
            asset.setFileName(fileName);
            asset.setFileSize(size);
            asset.setFileMd5(md5);
            asset.setMimeType(resolveStoredMimeType(target, file.getContentType()));
            asset.setStoragePath(target.toAbsolutePath().toString());
            asset.setAssetStatus(MediaAsset.STATUS_AVAILABLE);
            mediaAssetMapper.insert(asset);

            // 云盘上传同步登记 cloud_file 并累加配额（否则云盘列表恒空、配额恒为 0）
            Long cloudFileId = null;
            if (bizType == MediaAsset.BIZ_CLOUD) {
                cloudFileId = cloudFileService.registerFile(fileName, size, md5, asset.getStoragePath());
            }
            return new SaveResult(uuid, asset.getId(), cloudFileId, fileName, size, bizType);
        } catch (IOException | RuntimeException e) {
            deleteQuietly(target);
            throw e;
        }
    }

    /**
     * 媒体访问权判定
     * <p>上传者本人、消息收发双方、在群成员、动态作者及其好友可访问；其余用户拒绝。</p>
     */
    private boolean hasMediaAccess(Long userId, MediaAsset asset) {
        if (Objects.equals(asset.getOwnerId(), userId)) {
            return true;
        }
        // 聊天消息：收发双方与在群成员
        List<Message> messages = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .eq(Message::getMediaId, asset.getId()));
        for (Message msg : messages) {
            if (Objects.equals(msg.getSenderId(), userId) || Objects.equals(msg.getReceiverId(), userId)) {
                return true;
            }
            if (msg.getGroupId() != null && chatGroupService.isMember(userId, msg.getGroupId())) {
                return true;
            }
        }
        // 好友动态：作者本人与作者好友
        List<MomentMedia> momentMedias = momentMediaMapper.selectList(new LambdaQueryWrapper<MomentMedia>()
                .eq(MomentMedia::getMediaId, asset.getId()));
        for (MomentMedia momentMedia : momentMedias) {
            Moment moment = momentMapper.selectById(momentMedia.getMomentId());
            if (moment == null || !Objects.equals(Moment.STATUS_NORMAL, moment.getMomentStatus())) {
                continue;
            }
            if (Objects.equals(moment.getAuthorId(), userId)) {
                return true;
            }
            if (friendService.isFriend(userId, moment.getAuthorId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 取当前用户自己发起的上传会话；不存在/已过期/非本人一律拒绝
     */
    private UploadSession requireOwnedSession(String uploadId) {
        UploadSession session = uploadSessionMapper.selectOne(new LambdaQueryWrapper<UploadSession>()
                .eq(UploadSession::getUploadId, uploadId).last("LIMIT 1"));
        if (session == null) {
            throw new BizException(ErrorCode.CLOUD_UPLOAD_SESSION_INVALID);
        }
        Long uid = UserContext.requireUserId();
        if (!Objects.equals(session.getOwnerId(), uid)) {
            throw new BizException(ErrorCode.MEDIA_FORBIDDEN);
        }
        if (!Objects.equals(UploadSession.STATUS_UPLOADING, session.getSessionStatus())) {
            throw new BizException(ErrorCode.CLOUD_UPLOAD_SESSION_INVALID);
        }
        if (session.getExpireTime() != null && session.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BizException(ErrorCode.CLOUD_UPLOAD_SESSION_INVALID);
        }
        return session;
    }

    /**
     * media_asset 表无 biz_type 列，业务类型由 storage_path 中的 biz_ 目录承载
     */
    private void fillBizType(MediaAsset asset) {
        asset.setBizType(MediaStorageLayout.bizTypeOf(asset.getStoragePath()));
    }

    private Set<Integer> parseReceivedChunks(String raw) {
        Set<Integer> chunks = new LinkedHashSet<>();
        if (!StringUtils.hasText(raw)) {
            return chunks;
        }
        Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .forEach(s -> {
                    try {
                        chunks.add(Integer.parseInt(s));
                    } catch (NumberFormatException ignored) {
                        // 脏数据忽略
                    }
                });
        return chunks;
    }

    private String md5Of(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return DigestUtils.md5DigestAsHex(in);
        }
    }

    private String probeContentType(Path file) {
        try {
            return Files.probeContentType(file);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 落库用的 MIME 类型：以实际落盘文件探测结果为准，探测不到再退回客户端声明的类型。
     * <p>
     * 客户端（如 Electron 的 base64 → Blob）可能声明 application/octet-stream，
     * 直接入库会让音视频无法被浏览器解码（图片因浏览器嗅探字节而侥幸正常），
     * 因此通用二进制类型不再作为首选。
     */
    private String resolveStoredMimeType(Path target, String declared) {
        String probed = probeContentType(target);
        if (isSpecificMime(probed)) {
            return probed;
        }
        if (isSpecificMime(declared)) {
            return declared;
        }
        return probed != null && !probed.isBlank()
                ? probed
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    /** 是否为具体类型（排除 application/octet-stream 这类通用二进制类型） */
    private boolean isSpecificMime(String mime) {
        return mime != null && !mime.isBlank()
                && !MediaType.APPLICATION_OCTET_STREAM_VALUE.equalsIgnoreCase(mime);
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("清理文件失败 path={}, err={}", path, e.getMessage());
        }
    }

    private void deleteDirectoryRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }
    }
}
