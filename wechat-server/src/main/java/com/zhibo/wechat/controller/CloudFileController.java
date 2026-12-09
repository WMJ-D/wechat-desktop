package com.zhibo.wechat.controller;

import com.zhibo.wechat.common.Result;
import com.zhibo.wechat.dto.media.CloudFileVO;
import com.zhibo.wechat.entity.CloudFile;
import com.zhibo.wechat.service.CloudFileService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * 云端文件接口
 */
@RestController
@RequestMapping("/api/v1/cloud-files")
@RequiredArgsConstructor
public class CloudFileController {

    private final CloudFileService cloudFileService;

    @GetMapping
    public Result<List<CloudFileVO>> list(
            @RequestParam(required = false) Long beforeId,
            @RequestParam(defaultValue = "50") int limit) {
        List<CloudFile> files = cloudFileService.list(beforeId, limit);
        return Result.ok(files.stream().map(CloudFileVO::from).toList());
    }

    @GetMapping("/quota")
    public Result<Map<String, Long>> quota() {
        return Result.ok(cloudFileService.quota());
    }

    /** 聊天文件转存到个人云盘 */
    @PostMapping("/save-from-chat")
    public Result<Map<String, Long>> saveFromChat(@RequestParam Long messageId) {
        Long id = cloudFileService.saveFromChat(messageId);
        return Result.ok(Map.of("fileId", id));
    }

    @GetMapping("/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        CloudFile cf = cloudFileService.getForDownload(id);
        java.nio.file.Path path = Paths.get(cf.getStoragePath());
        if (!Files.exists(path)) {
            response.setStatus(404);
            return;
        }
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + java.net.URLEncoder.encode(cf.getFileName(),
                        java.nio.charset.StandardCharsets.UTF_8) + "\"");
        response.setContentLengthLong(cf.getFileSize());
        Files.copy(path, response.getOutputStream());
        response.getOutputStream().flush();
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        cloudFileService.delete(id);
        return Result.ok();
    }
}
