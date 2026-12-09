/**
 * SQLite 表结构定义（按 userId 分库）
 * 通过 PRAGMA user_version 实现版本迁移
 */

/** 当前 Schema 版本号 */
export const SCHEMA_VERSION = 4;

/** V1 建表语句 */
export const SCHEMA_V1 = `
-- 本地会话表
CREATE TABLE IF NOT EXISTS local_conversation (
    conversation_id    TEXT PRIMARY KEY,
    conversation_type  TEXT NOT NULL,
    target_id          INTEGER NOT NULL,
    target_name        TEXT NOT NULL,
    target_avatar      TEXT,
    last_msg_content   TEXT,
    last_msg_time      INTEGER,
    unread_count       INTEGER NOT NULL DEFAULT 0,
    status             TEXT NOT NULL DEFAULT 'ACTIVE',
    create_time        INTEGER NOT NULL,
    update_time        INTEGER NOT NULL
);

-- 本地消息表
CREATE TABLE IF NOT EXISTS local_message (
    client_msg_id      TEXT PRIMARY KEY,
    server_msg_id      INTEGER,
    conversation_id    TEXT NOT NULL,
    conversation_type  TEXT NOT NULL,
    sender_id          INTEGER NOT NULL,
    sender_nickname    TEXT,
    msg_type           TEXT NOT NULL,
    content            TEXT,
    media_local_path   TEXT,
    media_remote_id    TEXT,
    media_info         TEXT,
    status             TEXT NOT NULL DEFAULT 'SENDING',
    send_time          INTEGER NOT NULL,
    create_time        INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_msg_conv_time
    ON local_message (conversation_id, send_time DESC);
CREATE INDEX IF NOT EXISTS idx_msg_server_id
    ON local_message (server_msg_id);

-- 全文搜索虚拟表（仅索引文字与文件名）
CREATE VIRTUAL TABLE IF NOT EXISTS local_message_fts USING fts5 (
    client_msg_id UNINDEXED,
    content,
    tokenize = 'unicode61'
);

-- 同步游标表
CREATE TABLE IF NOT EXISTS sync_cursor (
    key         TEXT PRIMARY KEY,
    value       TEXT NOT NULL,
    update_time INTEGER NOT NULL
);

-- 媒体映射表（远端ID → 本地路径）
CREATE TABLE IF NOT EXISTS media_map (
    media_remote_id TEXT PRIMARY KEY,
    local_path      TEXT NOT NULL,
    file_size       INTEGER NOT NULL,
    file_md5        TEXT,
    download_status TEXT NOT NULL DEFAULT 'PENDING',
    update_time     INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_media_status ON media_map (download_status);
`;

/**
 * V2：消息增加发送者头像（气泡内展示头像）
 * 仅新增列，不改动历史数据
 */
export const SCHEMA_V2 = `
ALTER TABLE local_message ADD COLUMN sender_avatar TEXT;
`;

/**
 * V3：会话置顶 + 消息撤回标记
 * 仅新增列，不改动历史数据
 */
export const SCHEMA_V3 = `
ALTER TABLE local_conversation ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0;
ALTER TABLE local_message ADD COLUMN recalled INTEGER NOT NULL DEFAULT 0;
`;

/** 版本迁移映射：version → SQL */
export const MIGRATIONS: Record<number, string> = {
  1: SCHEMA_V1,
  2: SCHEMA_V2,
  3: SCHEMA_V3,
  // 4：消息扩展字段（引用、@、动态分享快照、合并转发摘要）
  4: `ALTER TABLE local_message ADD COLUMN extra TEXT;`,
};