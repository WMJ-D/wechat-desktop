package com.zhibo.wechat.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * 媒体/文件存储服务
 */
public interface FileStorageService {

    /** 初始化分片上传，返回 uploadId 与分片大小 */
    UploadSessionInfo initUpload(Long ownerId, int bizType, String fileName,
                                  long fileSize, String md5) throws IOException;

    /** 上传分片 */
    void uploadChunk(String uploadId, int chunkIndex, MultipartFile chunk) throws IOException;

    /** 完成上传：合并分片 + 校验 MD5/大小 + 写入 media_asset */
    CompleteResult completeUpload(String uploadId) throws IOException;

    /** 授权下载：返回绝对路径；无访问权抛 MEDIA_FORBIDDEN */
    String resolveDownloadPath(Long requestUserId, String fileUuid);

    /**
     * 公开读取头像：返回绝对路径。
     * <p>仅允许 biz_type=4 的头像媒体，其余类型抛 MEDIA_FORBIDDEN；
     * 聊天文件 / 云文件 / 动态媒体仍必须走鉴权下载接口。</p>
     */
    String resolveAvatarPath(String fileUuid);

    /** 简单直传（小文件） */
    SaveResult saveDirect(Long ownerId, int bizType, MultipartFile file) throws IOException;

    record UploadSessionInfo(String uploadId, int chunkSize, int totalChunks) {
    }

    /**
     * 上传完成结果
     *
     * @param fileUuid    对外暴露的存储UUID（发送消息时作为 mediaInfo.fileId）
     * @param fileSize    字节数
     * @param fileMd5     MD5
     * @param mediaId     media_asset 主键
     * @param cloudFileId cloud_file 主键，仅云盘上传（bizType=2）有值
     */
    record CompleteResult(String fileUuid, long fileSize, String fileMd5,
                          Long mediaId, Long cloudFileId) {
    }

    /**
     * 直传结果
     *
     * @param fileUuid    对外暴露的存储UUID
     * @param mediaId     media_asset 主键
     * @param cloudFileId cloud_file 主键，仅云盘上传（bizType=2）有值
     * @param fileName    原始文件名
     * @param fileSize    字节数
     * @param bizType     1聊天媒体 2云文件 3动态媒体
     */
    record SaveResult(String fileUuid, Long mediaId, Long cloudFileId,
                      String fileName, Long fileSize, Integer bizType) {
    }
}
