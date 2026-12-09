-- ============================================================
--  wechat-im 数据库升级脚本 V5：AI 助手（会话与消息）
--  说明：大模型 API 地址 / Key 不入库，仅由服务端配置文件注入
-- ============================================================

USE wechat_im;

-- ------------------------------------------------------------
-- 1. AI 会话表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `ai_conversation` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT       NOT NULL COMMENT '归属用户',
    `title`       VARCHAR(100) NOT NULL DEFAULT '新对话' COMMENT '会话标题（取首条提问前 30 字）',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除：0正常 1删除',
    PRIMARY KEY (`id`),
    KEY `idx_user_update` (`user_id`, `update_time`)
) ENGINE = InnoDB COMMENT ='AI 助手会话表';

-- ------------------------------------------------------------
-- 2. AI 消息表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `ai_message` (
    `id`              BIGINT     NOT NULL AUTO_INCREMENT,
    `conversation_id` BIGINT     NOT NULL COMMENT '所属 AI 会话',
    `role`            VARCHAR(20) NOT NULL COMMENT 'user / assistant',
    `content`         MEDIUMTEXT NULL COMMENT '消息正文',
    `meta`            JSON       NULL COMMENT '工具执行轨迹与页面跳转指令',
    `create_time`     DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`     DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`         TINYINT    NOT NULL DEFAULT 0 COMMENT '逻辑删除：0正常 1删除',
    PRIMARY KEY (`id`),
    KEY `idx_conversation` (`conversation_id`, `id`)
) ENGINE = InnoDB COMMENT ='AI 助手消息表';
