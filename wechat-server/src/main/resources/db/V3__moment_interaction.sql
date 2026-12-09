-- ============================================================
--  wechat-im 数据库升级脚本 V3：动态互动
--  对应需求：
--    1) 动态点赞 / 评论 / 分享（分享到聊天后点击进入查看）
--    2) 动态发布后修改隐私状态（可见范围）
--  说明：MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS，
--        本脚本按版本执行一次即可（与 V1/V2 配合使用）。
-- ============================================================

USE wechat_im;

-- ------------------------------------------------------------
-- 1. 动态点赞表：同一用户对同一动态只允许一条
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `moment_like` (
    `id`          BIGINT   NOT NULL AUTO_INCREMENT,
    `moment_id`   BIGINT   NOT NULL COMMENT '动态ID',
    `user_id`     BIGINT   NOT NULL COMMENT '点赞用户',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_moment_user` (`moment_id`, `user_id`),
    KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE = InnoDB COMMENT ='动态点赞表';

-- ------------------------------------------------------------
-- 2. 动态评论表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `moment_comment` (
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `moment_id`        BIGINT       NOT NULL COMMENT '动态ID',
    `user_id`          BIGINT       NOT NULL COMMENT '评论人',
    `content`          VARCHAR(500) NOT NULL COMMENT '评论内容（≤500字）',
    `reply_to_user_id` BIGINT       NULL COMMENT '回复的评论人（可空）',
    `status`           TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 2已删除',
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`          TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_moment_time` (`moment_id`, `create_time`),
    KEY `idx_user_time` (`user_id`, `create_time`)
) ENGINE = InnoDB COMMENT ='动态评论表';

-- ------------------------------------------------------------
-- 3. 消息类型扩展：7=动态分享卡片（content 存 momentId，extra 存快照）
-- ------------------------------------------------------------
ALTER TABLE `message`
    MODIFY COLUMN `msg_type` TINYINT NOT NULL
        COMMENT '1文字 2表情 3语音 4视频 5文件 6通话 7动态分享';
