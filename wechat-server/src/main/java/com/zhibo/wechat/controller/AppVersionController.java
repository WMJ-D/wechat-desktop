package com.zhibo.wechat.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhibo.wechat.common.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/**
 * 桌面客户端版本更新接口
 * <p>
 * 约定：把安装包与 version.json 一起放到后端的发布目录（默认 ./release，可由
 * {@code wechat.release-dir} 配置），version.json 内容形如：
 * <pre>
 * {
 *   "version": "1.0.1",
 *   "fileName": "WeChatIM-1.0.1-win-x64-setup.exe",
 *   "size": 91234567,
 *   "publishedAt": "2026-12-07T17:00:00",
 *   "notes": "修复会话列表与表情面板",
 *   "mandatory": false
 * }
 * </pre>
 * 前端探针 {@code GET /api/v1/app/version} 取到版本号，与自身版本比较决定是否提示更新。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/app")
@RequiredArgsConstructor
public class AppVersionController {

    private final ObjectMapper objectMapper;

    /** 发布目录：存放安装包与 version.json */
    @Value("${wechat.release-dir:./release}")
    private String releaseDir;

    /** 版本清单文件名 */
    private static final String VERSION_FILE = "version.json";

    /**
     * 最新版本信息。
     * 未部署版本清单时返回 data=null，前端据此视为「无可用更新」，不会弹错误提示。
     */
    @GetMapping("/version")
    public Result<Map<String, Object>> version() {
        Path versionFile = versionFile();
        if (versionFile == null) {
            return Result.ok((Map<String, Object>) null);
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> info = objectMapper.readValue(versionFile.toFile(), Map.class);
            info.put("downloadUrl", "/api/v1/app/download");
            return Result.ok(info);
        } catch (Exception e) {
            log.warn("读取版本清单失败 file={}, err={}", versionFile, e.getMessage());
            return Result.ok((Map<String, Object>) null);
        }
    }

    /**
     * 下载安装包（流式返回，文件名取自版本清单）。
     */
    @GetMapping("/download")
    public ResponseEntity<Resource> download() {
        Path versionFile = versionFile();
        if (versionFile == null) {
            return ResponseEntity.notFound().build();
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> info = objectMapper.readValue(versionFile.toFile(), Map.class);
            String fileName = info.get("fileName") == null ? null : String.valueOf(info.get("fileName"));
            if (fileName == null || fileName.isBlank()) {
                return ResponseEntity.notFound().build();
            }
            // 只允许下载发布目录内的文件，防止路径穿越
            Path base = releaseDirPath().toAbsolutePath().normalize();
            Path target = base.resolve(fileName).normalize();
            if (!target.startsWith(base) || !Files.exists(target)) {
                log.warn("安装包不存在 file={}", target);
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + target.getFileName() + "\"")
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(Files.size(target))
                    .body(new FileSystemResource(target));
        } catch (Exception e) {
            log.warn("准备安装包下载失败 err={}", e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }

    /** 版本清单路径（不存在返回 null） */
    private Path versionFile() {
        Path file = releaseDirPath().resolve(VERSION_FILE);
        return Files.exists(file) ? file : null;
    }

    private Path releaseDirPath() {
        return Paths.get(releaseDir).toAbsolutePath().normalize();
    }
}
