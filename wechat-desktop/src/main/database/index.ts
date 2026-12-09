import Database from 'better-sqlite3';
import path from 'node:path';
import fs from 'node:fs';
import { app } from 'electron';
import { MIGRATIONS, SCHEMA_VERSION } from './schema';
import { stripHtml } from '../../shared/richText';
import type { LocalConversation, LocalMessage } from '../../shared/types';

/**
 * SQLite 数据库管理器（按 userId 分库）
 * 文件命名：wechat_${userId}.db，存储于 userData 目录
 * 升级时只迁移数据，绝不清空既有数据
 */
class LocalDatabase {
  private db: Database.Database | null = null;
  private currentUserId: number | null = null;

  /** 初始化/切换到指定用户的数据库 */
  init(userId: number): void {
    if (this.currentUserId === userId && this.db) {
      return; // 已初始化
    }
    this.close();

    const userDataDir = app.getPath('userData');
    if (!fs.existsSync(userDataDir)) {
      fs.mkdirSync(userDataDir, { recursive: true });
    }
    const dbPath = path.join(userDataDir, `wechat_${userId}.db`);
    this.db = new Database(dbPath);
    this.db.pragma('journal_mode = WAL');
    this.db.pragma('synchronous = NORMAL');
    this.db.pragma('foreign_keys = ON');

    this.migrate();
    this.recoverInterruptedMessages();
    this.currentUserId = userId;
  }

  /**
   * 启动恢复：上次运行中断在"发送中"的消息无法再收到 ACK，
   * 统一标记为 FAILED 以便用户手动重试（保留原 clientMsgId 与内容）
   */
  private recoverInterruptedMessages(): void {
    const db = this.ensure();
    const info = db
      .prepare(`UPDATE local_message SET status = 'FAILED' WHERE status = 'SENDING'`)
      .run();
    if (info.changes > 0) {
      console.warn(`已将 ${info.changes} 条中断的消息标记为失败，可手动重试`);
    }
  }

  /** 版本迁移：只增不清 */
  private migrate(): void {
    if (!this.db) throw new Error('DB not initialized');
    const current = this.db.pragma('user_version', { simple: true }) as number;
    for (let v = current + 1; v <= SCHEMA_VERSION; v++) {
      const sql = MIGRATIONS[v];
      if (sql) {
        this.db.exec(sql);
        this.db.pragma(`user_version = ${v}`);
      }
    }
  }

  /** 关闭当前连接（不删除文件） */
  close(): void {
    if (this.db) {
      try {
        this.db.close();
      } catch (e) {
        console.error('关闭数据库失败', e);
      }
      this.db = null;
      this.currentUserId = null;
    }
  }

  private ensure(): Database.Database {
    if (!this.db) throw new Error('数据库未初始化，请先调用 db:init');
    return this.db;
  }

  // ============================================================
  //  消息操作
  // ============================================================

  /** 保存或更新消息（按 clientMsgId 幂等） */
  saveMessage(msg: LocalMessage): void {
    const db = this.ensure();
    const stmt = db.prepare(`
      INSERT INTO local_message (
        client_msg_id, server_msg_id, conversation_id, conversation_type,
        sender_id, sender_nickname, sender_avatar, msg_type, content,
        media_local_path, media_remote_id, media_info,
        status, recalled, send_time, create_time, extra
      ) VALUES (
        @clientMsgId, @serverMsgId, @conversationId, @conversationType,
        @senderId, @senderNickname, @senderAvatar, @msgType, @content,
        @mediaLocalPath, @mediaRemoteId, @mediaInfo,
        @status, @recalled, @sendTime, @createTime, @extra
      )
      ON CONFLICT(client_msg_id) DO UPDATE SET
        server_msg_id = COALESCE(excluded.server_msg_id, server_msg_id),
        status        = excluded.status,
        sender_avatar = COALESCE(excluded.sender_avatar, sender_avatar),
        media_local_path = COALESCE(excluded.media_local_path, media_local_path),
        extra         = COALESCE(excluded.extra, extra),
        recalled      = excluded.recalled,
        content       = CASE WHEN excluded.recalled = 1 THEN excluded.content ELSE content END
    `);
    stmt.run({
      clientMsgId: msg.clientMsgId,
      serverMsgId: msg.serverMsgId ?? null,
      conversationId: msg.conversationId,
      conversationType: msg.conversationType,
      senderId: msg.senderId,
      senderNickname: msg.senderNickname ?? null,
      senderAvatar: msg.senderAvatar ?? null,
      msgType: msg.msgType,
      content: msg.content ?? null,
      mediaLocalPath: msg.mediaLocalPath ?? null,
      mediaRemoteId: msg.mediaRemoteId ?? null,
      mediaInfo: msg.mediaInfo ? JSON.stringify(msg.mediaInfo) : null,
      status: msg.status,
      recalled: msg.recalled ? 1 : 0,
      sendTime: msg.sendTime,
      createTime: msg.createTime || Date.now(),
      extra: msg.extra ? JSON.stringify(msg.extra) : null,
    });

    // 文字或文件名进入 FTS 索引（撤回后不再参与检索；富文本只索引纯文本）
    if ((msg.msgType === 'TEXT' || msg.msgType === 'FILE' || msg.msgType === 'EMOJI') && !msg.recalled) {
      const ftsContent =
        msg.msgType === 'FILE'
          ? msg.mediaInfo?.fileName || stripHtml(msg.content ?? '')
          : stripHtml(msg.content ?? '');
      if (ftsContent) {
        // FTS5 虚拟表不支持 UPSERT，先删除同 client_msg_id 的旧索引再插入
        db.prepare(`DELETE FROM local_message_fts WHERE client_msg_id = ?`).run(msg.clientMsgId);
        db.prepare(
          `INSERT INTO local_message_fts (client_msg_id, content) VALUES (?, ?)`,
        ).run(msg.clientMsgId, ftsContent);
      }
    }
  }

  /** 分页查询会话消息（按 sendTime 倒序返回，再反转为时间正序） */
  getMessages(conversationId: string, beforeTime: number | null, limit: number): LocalMessage[] {
    const db = this.ensure();
    let rows: unknown[];
    if (beforeTime) {
      rows = db
        .prepare(
          `SELECT * FROM local_message
           WHERE conversation_id = ? AND send_time < ?
           ORDER BY send_time DESC LIMIT ?`,
        )
        .all(conversationId, beforeTime, limit);
    } else {
      rows = db
        .prepare(
          `SELECT * FROM local_message
           WHERE conversation_id = ?
           ORDER BY send_time DESC LIMIT ?`,
        )
        .all(conversationId, limit);
    }
    return (rows as Record<string, unknown>[]).map(rowToMessage).reverse();
  }

  /** 全文搜索（文字/文件名） */
  searchMessages(keyword: string, limit = 100): LocalMessage[] {
    const db = this.ensure();
    const rows = db
      .prepare(
        `SELECT m.* FROM local_message_fts f
         JOIN local_message m ON m.client_msg_id = f.client_msg_id
         WHERE f.content MATCH ?
         ORDER BY m.send_time DESC LIMIT ?`,
      )
      .all(escapeFtsKeyword(keyword), limit);
    return (rows as Record<string, unknown>[]).map(rowToMessage);
  }

  /** 删除单条消息 */
  deleteMessage(clientMsgId: string): void {
    const db = this.ensure();
    const tx = db.transaction(() => {
      db.prepare(`DELETE FROM local_message WHERE client_msg_id = ?`).run(clientMsgId);
      db.prepare(`DELETE FROM local_message_fts WHERE client_msg_id = ?`).run(clientMsgId);
    });
    tx();
  }

  /** 清空会话消息 */
  clearConversation(conversationId: string): void {
    const db = this.ensure();
    const tx = db.transaction(() => {
      db.prepare(
        `DELETE FROM local_message_fts WHERE client_msg_id IN (
           SELECT client_msg_id FROM local_message WHERE conversation_id = ?
         )`,
      ).run(conversationId);
      db.prepare(`DELETE FROM local_message WHERE conversation_id = ?`).run(conversationId);
    });
    tx();
  }

  /**
   * 删除会话条目（仅移除会话行，消息记录保留）
   * 用于把会话从列表中隐藏，但保留本地历史可再找回
   */
  deleteConversation(conversationId: string): void {
    const db = this.ensure();
    db.prepare(`DELETE FROM local_conversation WHERE conversation_id = ?`).run(conversationId);
  }

  /** 更新消息状态（ACK 回调） */
  updateMessageStatus(clientMsgId: string, status: string, serverMsgId?: number): void {
    const db = this.ensure();
    db.prepare(
      `UPDATE local_message SET status = ?, server_msg_id = COALESCE(?, server_msg_id)
       WHERE client_msg_id = ?`,
    ).run(status, serverMsgId ?? null, clientMsgId);
  }

  // ============================================================
  //  会话操作
  // ============================================================

  upsertConversation(conv: LocalConversation): void {
    const db = this.ensure();
    db.prepare(
      `INSERT INTO local_conversation (
         conversation_id, conversation_type, target_id, target_name, target_avatar,
         last_msg_content, last_msg_time, unread_count, status, pinned, create_time, update_time
       ) VALUES (
         @conversationId, @conversationType, @targetId, @targetName, @targetAvatar,
         @lastMsgContent, @lastMsgTime, @unreadCount, @status, @pinned, @now, @now
       )
       ON CONFLICT(conversation_id) DO UPDATE SET
         target_name      = excluded.target_name,
         target_avatar    = COALESCE(excluded.target_avatar, target_avatar),
         last_msg_content = COALESCE(excluded.last_msg_content, last_msg_content),
         last_msg_time    = COALESCE(excluded.last_msg_time, last_msg_time),
         unread_count     = excluded.unread_count,
         status           = excluded.status,
         pinned           = excluded.pinned,
         update_time      = excluded.update_time`,
    ).run({
      conversationId: conv.conversationId,
      conversationType: conv.conversationType,
      targetId: conv.targetId,
      targetName: conv.targetName,
      targetAvatar: conv.targetAvatar ?? null,
      lastMsgContent: conv.lastMsgContent ?? null,
      lastMsgTime: conv.lastMsgTime ?? null,
      unreadCount: conv.unreadCount,
      status: conv.status,
      pinned: conv.pinned ? 1 : 0,
      now: Date.now(),
    });
  }

  listConversations(): LocalConversation[] {
    const db = this.ensure();
    const rows = db
      .prepare(
        `SELECT * FROM local_conversation
         ORDER BY COALESCE(last_msg_time, update_time) DESC`,
      )
      .all();
    return (rows as Record<string, unknown>[]).map(rowToConversation);
  }

  // ============================================================
  //  同步游标
  // ============================================================

  getCursor(key: string): string | null {
    const db = this.ensure();
    const row = db.prepare(`SELECT value FROM sync_cursor WHERE key = ?`).get(key) as
      | { value: string }
      | undefined;
    return row?.value ?? null;
  }

  setCursor(key: string, value: string): void {
    const db = this.ensure();
    db.prepare(
      `INSERT INTO sync_cursor (key, value, update_time) VALUES (?, ?, ?)
       ON CONFLICT(key) DO UPDATE SET value = excluded.value, update_time = excluded.update_time`,
    ).run(key, value, Date.now());
  }
}

// ============================================================
//  行 → 对象映射
// ============================================================
function rowToMessage(row: Record<string, unknown>): LocalMessage {
  return {
    clientMsgId: row.client_msg_id as string,
    serverMsgId: row.server_msg_id as number | undefined,
    conversationId: row.conversation_id as string,
    conversationType: row.conversation_type as 'PRIVATE' | 'GROUP',
    senderId: row.sender_id as number,
    senderNickname: row.sender_nickname as string | undefined,
    senderAvatar: row.sender_avatar as string | undefined,
    msgType: row.msg_type as LocalMessage['msgType'],
    content: row.content as string | undefined,
    mediaLocalPath: row.media_local_path as string | undefined,
    mediaRemoteId: row.media_remote_id as string | undefined,
    mediaInfo: row.media_info ? JSON.parse(row.media_info as string) : undefined,
    extra: row.extra ? JSON.parse(row.extra as string) : undefined,
    status: row.status as LocalMessage['status'],
    recalled: row.recalled === 1,
    sendTime: row.send_time as number,
    createTime: row.create_time as number,
  };
}

function rowToConversation(row: Record<string, unknown>): LocalConversation {
  return {
    conversationId: row.conversation_id as string,
    conversationType: row.conversation_type as 'PRIVATE' | 'GROUP',
    targetId: row.target_id as number,
    targetName: row.target_name as string,
    targetAvatar: row.target_avatar as string | undefined,
    lastMsgContent: row.last_msg_content as string | undefined,
    lastMsgTime: row.last_msg_time as number | undefined,
    unreadCount: row.unread_count as number,
    status: row.status as LocalConversation['status'],
    pinned: row.pinned === 1,
  };
}

/** FTS5 关键字转义：将用户输入包装为短语查询，避免特殊字符崩溃 */
function escapeFtsKeyword(keyword: string): string {
  const cleaned = keyword.replace(/['"]/g, ' ').trim();
  if (!cleaned) return '""';
  return `"${cleaned}"`;
}

export const localDb = new LocalDatabase();