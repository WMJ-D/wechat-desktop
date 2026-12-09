package com.zhibo.wechat.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.media.MediaUploadVO;
import com.zhibo.wechat.entity.MediaAsset;
import com.zhibo.wechat.mapper.MediaAssetMapper;
import com.zhibo.wechat.security.UserContext;
import com.zhibo.wechat.service.FileStorageService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 媒体文件接口（聊天媒体 / 动态媒体 / 云文件）
 */
@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaController {

    private final FileStorageService fileStorageService;
    private final MediaAssetMapper mediaAssetMapper;

    /** 简单直传（小文件） */
    @PostMapping("/upload")
    public Result<MediaUploadVO> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "1") int bizType) throws IOException {
        Long uid = UserContext.requireUserId();
        FileStorageService.SaveResult saved = fileStorageService.saveDirect(uid, bizType, file);
        return Result.ok(MediaUploadVO.builder()
                .fileId(saved.fileUuid())
                .mediaId(saved.mediaId())
                .cloudFileId(saved.cloudFileId())
                .fileName(saved.fileName())
                .fileSize(saved.fileSize())
                .bizType(saved.bizType())
                .build());
    }

    /** 初始化分片上传 */
    @PostMapping("/upload-init")
    public Result<FileStorageService.UploadSessionInfo> initUpload(
            @RequestParam(defaultValue = "1") int bizType,
            @RequestParam String fileName,
            @RequestParam long fileSize,
            @RequestParam(required = false) String md5) throws IOException {
        Long uid = UserContext.requireUserId();
        return Result.ok(fileStorageService.initUpload(uid, bizType, fileName, fileSize, md5));
    }

    /** 上传分片 */
    @PostMapping("/upload-chunk")
    public Result<Void> uploadChunk(
            @RequestParam String uploadId,
            @RequestParam int chunkIndex,
            @RequestParam("chunk") MultipartFile chunk) throws IOException {
        fileStorageService.uploadChunk(uploadId, chunkIndex, chunk);
        return Result.ok();
    }

    /** 完成上传（合并分片并登记 media_asset） */
    @PostMapping("/upload-complete")
    public Result<FileStorageService.CompleteResult> complete(
            @RequestParam String uploadId) throws IOException {
        return Result.ok(fileStorageService.completeUpload(uploadId));
    }

    /** 下载媒体 */
    @GetMapping("/{fileUuid}/download")
    public void download(@PathVariable String fileUuid, HttpServletResponse response) throws IOException {
        Long uid = UserContext.requireUserId();
        String path = fileStorageService.resolveDownloadPath(uid, fileUuid);
        Path file = Paths.get(path);
        if (!Files.exists(file)) {
            response.setStatus(404);
            return;
        }
        String contentType = resolveContentType(fileUuid, file);
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                dispositionOf(contentType) + "; filename=\"" + file.getFileName() + "\"");
        response.setContentLengthLong(Files.size(file));
        Files.copy(file, response.getOutputStream());
        response.getOutputStream().flush();
    }

    /**
     * 公开读取头像（无需 Authorization）。
     * <p>头像需要被 &lt;img src&gt; 直接渲染，无法携带 Authorization 头，
     * 因此单独开放一个只读头像的接口；服务端仅允许 biz_type=4 的头像媒体，
     * 其余媒体仍走 {@code /download} 鉴权接口（spec 4.3.4）。</p>
     */
    @GetMapping("/{fileUuid}/avatar")
    public void avatar(@PathVariable String fileUuid, HttpServletResponse response) throws IOException {
        String path = fileStorageService.resolveAvatarPath(fileUuid);
        Path file = Paths.get(path);
        if (!Files.exists(file)) {
            response.setStatus(404);
            return;
        }
        String contentType = resolveContentType(fileUuid, file);
        response.setContentType(contentType);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "inline; filename=\"" + file.getFileName() + "\"");
        response.setContentLengthLong(Files.size(file));
        Files.copy(file, response.getOutputStream());
        response.getOutputStream().flush();
    }

    /**
     * 解析真实 MIME 类型：优先取 media_asset.mime_type，
     * 但历史数据里大量记录为 application/octet-stream（客户端未声明类型），
     * 该类型会让浏览器无法解码音视频，因此这种情况改为按扩展名推断、最后文件探测。
     */
    private String resolveContentType(String fileUuid, Path file) {
        MediaAsset asset = mediaAssetMapper.selectOne(new LambdaQueryWrapper<MediaAsset>()
                .eq(MediaAsset::getFileUuid, fileUuid).last("LIMIT 1"));
        if (asset != null && StringUtils.hasText(asset.getMimeType())
                && !MediaType.APPLICATION_OCTET_STREAM_VALUE.equalsIgnoreCase(asset.getMimeType())) {
            return asset.getMimeType();
        }
        String byExtension = guessMimeType(file.getFileName().toString());
        if (byExtension != null) {
            return byExtension;
        }
        try {
            String probed = Files.probeContentType(file);
            if (StringUtils.hasText(probed)) {
                return probed;
            }
        } catch (IOException ignored) {
            // 探测失败按默认类型处理
        }
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    /** 图片/音视频以内联方式展示，其余仍作为附件下载 */
    private String dispositionOf(String contentType) {
        if (contentType != null
                && (contentType.startsWith("image/") || contentType.startsWith("video/")
                || contentType.startsWith("audio/"))) {
            return "inline";
        }
        return "attachment";
    }

    /** 常见扩展名 → MIME（media_asset.mime_type 缺失时的兜底推断） */
    private String guessMimeType(String fileName) {
        String name = fileName.toLowerCase();
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".gif")) return "image/gif";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".bmp")) return "image/bmp";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".mp4")) return "video/mp4";
        if (name.endsWith(".mov")) return "video/quicktime";
        if (name.endsWith(".webm")) return "video/webm";
        if (name.endsWith(".mkv")) return "video/x-matroska";
        if (name.endsWith(".avi")) return "video/x-msvideo";
        if (name.endsWith(".mp3")) return "audio/mpeg";
        if (name.endsWith(".wav")) return "audio/wav";
        if (name.endsWith(".m4a")) return "audio/mp4";
        if (name.endsWith(".ogg")) return "audio/ogg";
        if (name.endsWith(".pdf")) return "application/pdf";
        if (name.endsWith(".txt")) return "text/plain";
        if (name.endsWith(".json")) return "application/json";
        return null;
    }
}
