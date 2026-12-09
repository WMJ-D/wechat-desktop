package com.zhibo.wechat.service.impl;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 媒体物理存储布局
 * <p>目录约定：{uploadDir}/biz_{bizType}/{yyyyMM}/{ownerId}/{uuid}{ext}</p>
 * <p>media_asset 表没有 biz_type 列，业务类型（1聊天 2云盘 3动态）由目录名中的 biz_ 段承载，
 * 与 upload_session.biz_type 语义一致。</p>
 */
final class MediaStorageLayout {

    /** 业务目录前缀：biz_{bizType} */
    private static final String BIZ_DIR_PREFIX = "biz_";

    /** 业务目录匹配：biz_数字 */
    private static final Pattern BIZ_DIR_PATTERN = Pattern.compile("biz_(\\d+)");

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    private MediaStorageLayout() {
    }

    /**
     * 构造业务类型存储目录
     */
    static Path bizDir(String uploadDir, int bizType, long ownerId) {
        String month = LocalDateTime.now().format(MONTH_FORMATTER);
        return Paths.get(uploadDir, BIZ_DIR_PREFIX + bizType, month, String.valueOf(ownerId));
    }

    /**
     * 从存储路径解析业务类型；无法解析时返回 -1
     */
    static int bizTypeOf(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            return -1;
        }
        Matcher matcher = BIZ_DIR_PATTERN.matcher(storagePath.replace('\\', '/'));
        if (!matcher.find()) {
            return -1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * 清洗上传文件名：去路径穿越（..）与路径分隔符
     */
    static String sanitizeFileName(String rawName) {
        String name = rawName == null ? "" : rawName.trim();
        name = name.replace("..", "").replaceAll("[/\\\\]", "_");
        return name.isBlank() ? "file" : name;
    }

    /**
     * 提取扩展名（含点，如 ".mp4"）；无扩展名返回空串
     */
    static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot >= 0 ? fileName.substring(dot) : "";
    }
}
