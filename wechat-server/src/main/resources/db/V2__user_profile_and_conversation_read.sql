-- ============================================================
--  wechat-im 数据库迁移脚本 V2
--  新增内容：
--    1. user.phone                绑定手机号（NULL = 未绑定）
--    2. conversation.last_read_msg_id  最后已读消息ID（已读水位线）
--  MySQL 8.0 / InnoDB
--  说明：本脚本幂等，可重复执行；不修改 V1__init.sql
--  用法：mysql -uroot -p < wechat-server/src/main/resources/db/V2__user_profile_and_conversation_read.sql
--  注意：库名与 V1__init.sql 一致为 wechat_im，若实际库名不同请先改脚本中的 USE 行
-- ============================================================

USE wechat_im;

SET @db := DATABASE();

-- ------------------------------------------------------------
-- 1. user.phone：绑定手机号
--    MySQL 唯一索引天然允许存在多个 NULL，未绑定用户可重复
-- ------------------------------------------------------------
SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'user' AND COLUMN_NAME = 'phone'),
    'SELECT ''user.phone already exists'' AS info',
    'ALTER TABLE `user` ADD COLUMN `phone` VARCHAR(20) NULL COMMENT ''绑定手机号'' AFTER `avatar`'
  )
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 手机号唯一索引：同一手机号只能被一个用户绑定
SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.STATISTICS
           WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'user' AND INDEX_NAME = 'uk_user_phone'),
    'SELECT ''uk_user_phone already exists'' AS info',
    'ALTER TABLE `user` ADD UNIQUE KEY `uk_user_phone` (`phone`)'
  )
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------------------
-- 2. conversation.last_read_msg_id：最后已读消息ID
--    作为「已读水位线」，未读数 = 对方发来的 message.id > 该值 的消息条数
-- ------------------------------------------------------------
SET @sql := (
  SELECT IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'conversation' AND COLUMN_NAME = 'last_read_msg_id'),
    'SELECT ''conversation.last_read_msg_id already exists'' AS info',
    'ALTER TABLE `conversation` ADD COLUMN `last_read_msg_id` BIGINT NULL COMMENT ''最后已读消息ID'' AFTER `last_msg_id`'
  )
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
