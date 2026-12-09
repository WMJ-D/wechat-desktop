-- ============================================================
--  wechat-im 数据库升级脚本 V4：合并转发 + 用户资料卡
-- ============================================================

USE wechat_im;

-- 1. 合并转发：extra 保存整段聊天记录快照，需要更大的字段
ALTER TABLE `message`
    MODIFY COLUMN `extra` MEDIUMTEXT NULL COMMENT '扩展信息（JSON：@提及、引用、动态快照、合并转发记录）';

-- 2. 消息类型扩展：8=合并转发
ALTER TABLE `message`
    MODIFY COLUMN `msg_type` TINYINT NOT NULL
        COMMENT '1文字 2表情 3语音 4视频 5文件 6通话 7动态分享 8合并转发';
