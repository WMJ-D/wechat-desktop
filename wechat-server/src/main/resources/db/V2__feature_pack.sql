-- ============================================================
--  wechat-im 数据库升级脚本 V2：功能增强包
--  对应需求：
--    1) 好友备注 / 群内 @
--    2) 消息多操作 / 多选批量操作
--    3) 群设置（群公告、管理员、群昵称、非好友成员直聊开关）
--    4) 历史聊天记录按类型检索
--    5) 动态可见范围（谁可以看）
--    6) 动态媒体自动入云盘
--  说明：MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS，
--        本脚本按版本执行一次即可（与 V1 配合使用）。
-- ============================================================

USE wechat_im;

-- ------------------------------------------------------------
-- 1. 群表：群公告 + 非好友成员直聊开关
-- ------------------------------------------------------------
ALTER TABLE `chat_group`
    ADD COLUMN `notice` VARCHAR(500) NULL COMMENT '群公告（群主/管理员可编辑）' AFTER `avatar`,
    ADD COLUMN `allow_non_friend_chat` TINYINT NOT NULL DEFAULT 0
        COMMENT '允许群内非好友成员直接聊天：0关闭 1开启（群主/管理员设置）' AFTER `notice`;

-- ------------------------------------------------------------
-- 2. 群成员表：我在本群的昵称 + 管理员角色
--    member_role：0群主 1普通成员 2管理员
-- ------------------------------------------------------------
ALTER TABLE `group_member`
    ADD COLUMN `group_nickname` VARCHAR(32) NULL COMMENT '我在本群的昵称（仅群内展示）' AFTER `member_role`,
    MODIFY COLUMN `member_role` TINYINT NOT NULL DEFAULT 1
        COMMENT '0群主 1普通成员 2管理员';

-- ------------------------------------------------------------
-- 3. 消息表：扩展信息（@提及、引用回复、合并转发摘要）
--    以 JSON 字符串存放，避免频繁加列
-- ------------------------------------------------------------
ALTER TABLE `message`
    ADD COLUMN `extra` VARCHAR(2000) NULL
        COMMENT '扩展JSON：{"mentions":[userId...],"quote":{...},"forward":"摘要"}' AFTER `media_id`;

-- ------------------------------------------------------------
-- 4. 动态表：可见范围
--    visibility：1公开（全部好友可见） 2私密（仅自己） 3部分可见 4不给谁看
-- ------------------------------------------------------------
ALTER TABLE `moment`
    ADD COLUMN `visibility` TINYINT NOT NULL DEFAULT 1
        COMMENT '1公开 2私密 3部分可见 4不给谁看' AFTER `text`;

-- ------------------------------------------------------------
-- 5. 动态可见范围名单表（visibility=3 白名单 / 4 黑名单）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `moment_audience` (
    `id`          BIGINT  NOT NULL AUTO_INCREMENT,
    `moment_id`   BIGINT  NOT NULL COMMENT '动态ID',
    `user_id`     BIGINT  NOT NULL COMMENT '被选中的用户ID',
    `audience_type` TINYINT NOT NULL COMMENT '3部分可见 4不给谁看（与 moment.visibility 对应）',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_moment_user` (`moment_id`, `user_id`),
    KEY `idx_user` (`user_id`)
) ENGINE = InnoDB COMMENT ='动态可见范围名单表';

-- ------------------------------------------------------------
-- 6. 云端文件表：来源扩展为 3=动态附件
-- ------------------------------------------------------------
ALTER TABLE `cloud_file`
    MODIFY COLUMN `source_type` TINYINT NOT NULL DEFAULT 1
        COMMENT '1本地上传 2聊天转存 3动态附件';

-- ------------------------------------------------------------
-- 7. 历史记录检索索引（按消息类型过滤 + 时间排序）
-- ------------------------------------------------------------
ALTER TABLE `message`
    ADD KEY `idx_group_type_time` (`group_id`, `msg_type`, `send_time`),
    ADD KEY `idx_conv_type_time` (`conversation_id`, `msg_type`, `send_time`);
