package com.zhibo.wechat.service;

import com.zhibo.wechat.entity.CloudFile;

import java.util.List;
import java.util.Map;

/**
 * 云端文件服务
 */
public interface CloudFileService {

    /** 注册上传完成的文件（来源：本地上传） */
    Long registerFile(String fileName, Long fileSize, String fileMd5, String storagePath);

    /** 统计指定存储路径已登记的云文件数（同一物理文件不重复入库） */
    long countByStoragePath(String storagePath);

    /**
     * 注册文件并累加配额
     *
     * @param sourceType 1本地上传 2聊天转存
     * @param sourceMsgId 来源消息ID（聊天转存时关联原消息）
     */
    Long registerFile(String fileName, Long fileSize, String fileMd5, String storagePath,
                      Integer sourceType, Long sourceMsgId);

    /** 文件列表（时间倒序） */
    List<CloudFile> list(Long beforeId, int limit);

    /** 配额信息 */
    Map<String, Long> quota();

    /** 配额预校验：剩余空间不足时抛 CLOUD_QUOTA_NOT_ENOUGH（不写库） */
    void assertQuotaAvailable(long fileSize);

    /** 聊天文件转存 */
    Long saveFromChat(Long messageId);

    /** 删除文件（仅所有者） */
    void delete(Long id);

    /** 授权下载 */
    CloudFile getForDownload(Long id);
}
