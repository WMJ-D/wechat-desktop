-- ============================================================
--  wechat-im 数据库初始化脚本 V1
--  MySQL 8.0 / InnoDB / utf8mb4
--  说明：本脚本幂等，可重复执行；表结构含逻辑删除与审计字段
-- ============================================================

CREATE DATABASE IF NOT EXISTS wechat_im
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_general_ci;

USE wechat_im;

-- ------------------------------------------------------------
-- 1. 用户表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `account`          VARCHAR(32)  NOT NULL COLLATE utf8mb4_general_ci COMMENT '登录账号（忽略大小写唯一）',
    `nickname`         VARCHAR(32)  NOT NULL COMMENT '昵称',
    `password_hash`    VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    `avatar`           VARCHAR(255) NULL COMMENT '头像URL',
    `status`           TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1正常 0禁用',
    `lock_until`       DATETIME     NULL COMMENT '登录锁定截止时间',
    `cloud_used_bytes` BIGINT       NOT NULL DEFAULT 0 COMMENT '云空间已用字节数',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`          TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0正常 1删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_account` (`account`)
) ENGINE = InnoDB COMMENT ='用户表';

-- ------------------------------------------------------------
-- 2. 好友分组表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `friend_group` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT      NOT NULL COMMENT '所属用户',
    `name`        VARCHAR(32) NOT NULL COMMENT '分组名',
    `group_type`  TINYINT     NOT NULL DEFAULT 1 COMMENT '0默认分组 1自定义分组',
    `sort`        INT         NOT NULL DEFAULT 0 COMMENT '排序',
    `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`     TINYINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_name` (`user_id`, `name`),
    KEY `idx_user` (`user_id`)
) ENGINE = InnoDB COMMENT ='好友分组表';

-- ------------------------------------------------------------
-- 3. 好友关系表（双向各存一条）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `friend` (
    `id`          BIGINT   NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT   NOT NULL COMMENT '本人用户ID',
    `friend_id`   BIGINT   NOT NULL COMMENT '好友用户ID',
    `group_id`    BIGINT   NOT NULL COMMENT '所属分组ID',
    `remark`      VARCHAR(64) NULL COMMENT '备注名',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`     TINYINT  NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_friend` (`user_id`, `friend_id`),
    KEY `idx_user_group` (`user_id`, `group_id`),
    KEY `idx_friend` (`friend_id`)
) ENGINE = InnoDB COMMENT ='好友关系表';

-- ------------------------------------------------------------
-- 4. 好友申请表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `friend_request` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `from_user_id`   BIGINT       NOT NULL COMMENT '发起人',
    `to_user_id`     BIGINT       NOT NULL COMMENT '接收人',
    `verify_message` VARCHAR(200) NULL COMMENT '验证说明（≤100字）',
    `request_status` TINYINT      NOT NULL DEFAULT 0 COMMENT '0待处理 1已同意 2已拒绝',
    `request_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `handle_time`    DATETIME     NULL COMMENT '处理时间',
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`        TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_to_status` (`to_user_id`, `request_status`),
    KEY `idx_from_to` (`from_user_id`, `to_user_id`)
) ENGINE = InnoDB COMMENT ='好友申请表';

-- ------------------------------------------------------------
-- 5. 会话表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `conversation` (
    `id`                BIGINT   NOT NULL AUTO_INCREMENT,
    `conversation_type` TINYINT  NOT NULL COMMENT '1单聊 2群聊',
    `target_id`         BIGINT   NOT NULL COMMENT '单聊为好友ID，群聊为群ID',
    `owner_id`          BIGINT   NOT NULL COMMENT '会话归属用户',
    `last_msg_id`       BIGINT   NULL COMMENT '最后一条消息ID',
    `last_msg_time`     DATETIME NULL COMMENT '最后消息时间',
    `create_time`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`           TINYINT  NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_owner_type_target` (`owner_id`, `conversation_type`, `target_id`),
    KEY `idx_owner_time` (`owner_id`, `last_msg_time`)
) ENGINE = InnoDB COMMENT ='会话表';

-- ------------------------------------------------------------
-- 6. 消息表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `message` (
    `id`                BIGINT       NOT NULL AUTO_INCREMENT,
    `client_msg_id`     VARCHAR(64)  NOT NULL COMMENT '客户端消息ID（UUID，幂等键）',
    `conversation_type` TINYINT      NOT NULL COMMENT '1单聊 2群聊',
    `conversation_id`   BIGINT       NOT NULL COMMENT '会话ID',
    `sender_id`         BIGINT       NOT NULL COMMENT '发送者',
    `receiver_id`       BIGINT       NULL COMMENT '单聊接收者',
    `group_id`          BIGINT       NULL COMMENT '群聊群ID',
    `msg_type`          TINYINT      NOT NULL COMMENT '1文字 2表情 3语音 4视频 5文件 6通话',
    `content`           TEXT         NULL COMMENT '文本内容',
    `media_id`          BIGINT       NULL COMMENT '关联媒体ID',
    `status`            TINYINT      NOT NULL DEFAULT 1 COMMENT '1已发送 2撤回（首版不用）',
    `send_time`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '服务端发送时间',
    `create_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`           TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_client_msg_id` (`client_msg_id`),
    KEY `idx_conversation_time` (`conversation_id`, `send_time`),
    KEY `idx_receiver_time` (`receiver_id`, `send_time`),
    KEY `idx_group_time` (`group_id`, `send_time`)
) ENGINE = InnoDB COMMENT ='消息表';

-- ------------------------------------------------------------
-- 7. 媒体资源表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `media_asset` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `file_uuid`    VARCHAR(64)  NOT NULL COMMENT '存储UUID（对外暴露）',
    `owner_id`     BIGINT       NOT NULL COMMENT '上传者',
    `file_name`    VARCHAR(255) NOT NULL COMMENT '原始文件名',
    `file_size`    BIGINT       NOT NULL COMMENT '字节数',
    `file_md5`     VARCHAR(64)  NULL COMMENT 'MD5',
    `mime_type`    VARCHAR(128) NULL COMMENT 'MIME 类型',
    `storage_path` VARCHAR(512) NOT NULL COMMENT '服务端存储路径',
    `duration`     INT          NULL COMMENT '语音/视频时长（秒）',
    `width`        INT          NULL COMMENT '宽',
    `height`       INT          NULL COMMENT '高',
    `asset_status` TINYINT      NOT NULL DEFAULT 0 COMMENT '0上传中 1可用 2失败',
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`      TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_file_uuid` (`file_uuid`),
    KEY `idx_owner` (`owner_id`)
) ENGINE = InnoDB COMMENT ='媒体资源表';

-- ------------------------------------------------------------
-- 8. 群表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `chat_group` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `name`         VARCHAR(64) NOT NULL COMMENT '群名称',
    `owner_id`     BIGINT      NOT NULL COMMENT '群主',
    `avatar`       VARCHAR(255) NULL,
    `group_status` TINYINT     NOT NULL DEFAULT 1 COMMENT '1正常 2已解散',
    `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`      TINYINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_owner` (`owner_id`)
) ENGINE = InnoDB COMMENT ='群表';

-- ------------------------------------------------------------
-- 9. 群成员表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `group_member` (
    `id`            BIGINT   NOT NULL AUTO_INCREMENT,
    `group_id`      BIGINT   NOT NULL,
    `user_id`       BIGINT   NOT NULL,
    `member_role`   TINYINT  NOT NULL DEFAULT 1 COMMENT '0群主 1普通成员',
    `member_status` TINYINT  NOT NULL DEFAULT 1 COMMENT '1在群 2已退群',
    `join_time`     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入群时间（控制历史可见）',
    `create_time`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`       TINYINT  NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_group_user` (`group_id`, `user_id`),
    KEY `idx_user_status` (`user_id`, `member_status`)
) ENGINE = InnoDB COMMENT ='群成员表';

-- ------------------------------------------------------------
-- 10. 好友动态表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `moment` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT,
    `author_id`     BIGINT       NOT NULL COMMENT '作者',
    `text`          VARCHAR(2000) NULL COMMENT '正文（≤1000字）',
    `moment_status` TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 2已删除',
    `publish_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`       TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_author_time` (`author_id`, `publish_time`),
    KEY `idx_publish_time` (`publish_time`)
) ENGINE = InnoDB COMMENT ='好友动态表';

-- ------------------------------------------------------------
-- 11. 动态媒体关联表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `moment_media` (
    `id`          BIGINT  NOT NULL AUTO_INCREMENT,
    `moment_id`   BIGINT  NOT NULL,
    `media_id`    BIGINT  NOT NULL,
    `media_type`  TINYINT NOT NULL COMMENT '1图片 2视频',
    `sort`        INT     NOT NULL DEFAULT 0 COMMENT '排序',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_moment` (`moment_id`)
) ENGINE = InnoDB COMMENT ='动态媒体关联表';

-- ------------------------------------------------------------
-- 12. 云端文件表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cloud_file` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `owner_id`     BIGINT       NOT NULL,
    `file_name`    VARCHAR(255) NOT NULL,
    `file_size`    BIGINT       NOT NULL,
    `file_md5`     VARCHAR(64)  NULL,
    `storage_path` VARCHAR(512) NOT NULL,
    `file_status`  TINYINT      NOT NULL DEFAULT 0 COMMENT '0上传中 1可用 2失败',
    `source_type`  TINYINT      NOT NULL DEFAULT 1 COMMENT '1本地上传 2聊天转存',
    `source_msg_id` BIGINT      NULL COMMENT '转存来源消息ID',
    `upload_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`      TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_owner_time` (`owner_id`, `upload_time`)
) ENGINE = InnoDB COMMENT ='云端文件表';

-- ------------------------------------------------------------
-- 13. 通话记录表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `call_record` (
    `id`               BIGINT   NOT NULL AUTO_INCREMENT,
    `call_id`          VARCHAR(64) NOT NULL COMMENT '通话UUID',
    `caller_id`        BIGINT   NOT NULL,
    `callee_id`        BIGINT   NOT NULL,
    `call_type`        TINYINT  NOT NULL COMMENT '1语音 2视频',
    `call_result`      TINYINT  NOT NULL COMMENT '1已接通 2拒绝 3取消 4未接听 5忙线 6异常结束',
    `duration_seconds` INT      NOT NULL DEFAULT 0,
    `start_time`       DATETIME NULL COMMENT '接通时间',
    `end_time`         DATETIME NULL,
    `create_time`      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`          TINYINT  NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_call_id` (`call_id`),
    KEY `idx_caller_time` (`caller_id`, `create_time`),
    KEY `idx_callee_time` (`callee_id`, `create_time`)
) ENGINE = InnoDB COMMENT ='通话记录表';

-- ------------------------------------------------------------
-- 14. 离线消息表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `offline_message` (
    `id`          BIGINT   NOT NULL AUTO_INCREMENT,
    `message_id`  BIGINT   NOT NULL COMMENT '关联消息ID',
    `receiver_id` BIGINT   NOT NULL COMMENT '接收者',
    `expire_time` DATETIME NOT NULL COMMENT '过期时间（30天后）',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_msg_receiver` (`message_id`, `receiver_id`),
    KEY `idx_receiver_time` (`receiver_id`, `create_time`),
    KEY `idx_expire` (`expire_time`)
) ENGINE = InnoDB COMMENT ='离线消息表';

-- ------------------------------------------------------------
-- 15. JWT 令牌黑名单表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `token_blacklist` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `token_id`    VARCHAR(64)  NOT NULL COMMENT 'JWT jti',
    `user_id`     BIGINT       NOT NULL,
    `expire_time` DATETIME     NOT NULL COMMENT '令牌原过期时间',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_token_id` (`token_id`),
    KEY `idx_expire` (`expire_time`)
) ENGINE = InnoDB COMMENT ='JWT 黑名单表';

-- ------------------------------------------------------------
-- 16. 分片上传会话表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `upload_session` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `upload_id`      VARCHAR(64)  NOT NULL COMMENT '上传会话UUID',
    `owner_id`       BIGINT       NOT NULL,
    `biz_type`       TINYINT      NOT NULL COMMENT '1聊天媒体 2云文件 3动态媒体',
    `file_name`      VARCHAR(255) NOT NULL,
    `file_size`      BIGINT       NOT NULL,
    `file_md5`       VARCHAR(64)  NULL,
    `chunk_size`     INT          NOT NULL,
    `total_chunks`   INT          NOT NULL,
    `received_chunks` VARCHAR(2048) NULL COMMENT '已收分片位图（逗号分隔）',
    `storage_path`   VARCHAR(512) NULL COMMENT '合并后路径',
    `session_status` TINYINT      NOT NULL DEFAULT 0 COMMENT '0上传中 1完成 2失败 3过期',
    `expire_time`    DATETIME     NOT NULL,
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_upload_id` (`upload_id`),
    KEY `idx_owner` (`owner_id`),
    KEY `idx_expire` (`expire_time`)
) ENGINE = InnoDB COMMENT ='分片上传会话表';

-- ------------------------------------------------------------
-- 17. 审计日志表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `audit_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `operator_id` BIGINT       NULL COMMENT '操作者用户ID',
    `module`      VARCHAR(64)  NOT NULL COMMENT '业务模块',
    `action`      VARCHAR(64)  NOT NULL COMMENT '操作类型',
    `target`      VARCHAR(128) NULL COMMENT '操作对象',
    `result`      TINYINT      NOT NULL COMMENT '1成功 0失败',
    `error_code`  INT          NULL,
    `trace_id`    VARCHAR(64)  NULL,
    `ip`          VARCHAR(64)  NULL,
    `user_agent`  VARCHAR(255) NULL,
    `detail`      VARCHAR(1024) NULL COMMENT '脱敏后的附加信息',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_operator_time` (`operator_id`, `create_time`),
    KEY `idx_module_time` (`module`, `create_time`),
    KEY `idx_create_time` (`create_time`)
) ENGINE = InnoDB COMMENT ='审计日志表';