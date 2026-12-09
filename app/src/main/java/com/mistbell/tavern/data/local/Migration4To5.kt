package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 迁移的起止版本：写成常量，免得版本号被 detekt 当成魔法数字。 */
private const val FROM_VERSION = 4
private const val TO_VERSION = 5

/**
 * v4 → v5：账本、消息树、会话绑定、会话记忆。
 *
 * 立绘已经占了 v4，所以这些表一起进这一版。
 * messages.parent_id 只加列、不加外键：SQLite 的 ALTER 加不了外键，
 * 新建库的实体也不声明这道外键，两边的表结构才能对上。
 * 旧会话的 memory_enabled 留空，表示记忆保持关闭。
 */
class Migration4To5 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(ADD_LEAF)
        db.execSQL(ADD_MEMORY_FLAG)
        db.execSQL(ADD_PARENT)
        db.execSQL(CREATE_LEDGERS)
        db.execSQL(INDEX_LEDGERS_CONVERSATION)
        db.execSQL(INDEX_LEDGERS_TURN)
        db.execSQL(CREATE_BINDINGS)
        db.execSQL(INDEX_BINDINGS_CONVERSATION)
        db.execSQL(INDEX_BINDINGS_KIND)
        db.execSQL(CREATE_MEMORIES)
        db.execSQL(INDEX_MEMORIES_CONVERSATION)
        chainMessages(db)
        bindWorldBooks(db)
    }

    private fun chainMessages(db: SupportSQLiteDatabase) {
        val conversationIds = longs(db, "SELECT id FROM conversations")
        conversationIds.forEach { conversationId -> chainOne(db, conversationId) }
    }

    private fun chainOne(
        db: SupportSQLiteDatabase,
        conversationId: Long,
    ) {
        val messageIds =
            longs(
                db,
                "SELECT id FROM messages WHERE conversation_id = ? ORDER BY created_at ASC, id ASC",
                conversationId,
            )
        var parent: Long? = null
        messageIds.forEach { id ->
            if (parent != null) {
                db.execSQL("UPDATE messages SET parent_id = ? WHERE id = ?", arrayOf<Any>(parent, id))
            }
            parent = id
        }
        val leaf = messageIds.lastOrNull() ?: return
        db.execSQL(
            "UPDATE conversations SET active_leaf_message_id = ? WHERE id = ?",
            arrayOf<Any>(leaf, conversationId),
        )
    }

    private fun bindWorldBooks(db: SupportSQLiteDatabase) {
        db.execSQL(COPY_WORLD_BOOK_BINDINGS)
    }

    private fun longs(
        db: SupportSQLiteDatabase,
        sql: String,
        arg: Long? = null,
    ): List<Long> {
        val ids = mutableListOf<Long>()
        val cursor =
            if (arg == null) {
                db.query(sql)
            } else {
                db.query(sql, arrayOf<Any>(arg))
            }
        cursor.use {
            while (it.moveToNext()) ids += it.getLong(0)
        }
        return ids
    }

    private companion object {
        const val ADD_LEAF = "ALTER TABLE `conversations` ADD COLUMN `active_leaf_message_id` INTEGER"
        const val ADD_MEMORY_FLAG = "ALTER TABLE `conversations` ADD COLUMN `memory_enabled` INTEGER"
        const val ADD_PARENT = "ALTER TABLE `messages` ADD COLUMN `parent_id` INTEGER"
        const val CREATE_LEDGERS =
            "CREATE TABLE IF NOT EXISTS `ledgers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`conversation_id` INTEGER NOT NULL, `turn_id` INTEGER NOT NULL, `phase` TEXT NOT NULL, " +
                "`variant_message_id` INTEGER, `schema_version` INTEGER NOT NULL, `ledger_json` TEXT NOT NULL, " +
                "`digest` TEXT NOT NULL, `created_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        const val INDEX_LEDGERS_CONVERSATION =
            "CREATE INDEX IF NOT EXISTS `index_ledgers_conversation_id` ON `ledgers` (`conversation_id`)"
        const val INDEX_LEDGERS_TURN =
            "CREATE INDEX IF NOT EXISTS `index_ledgers_turn_id_phase` ON `ledgers` (`turn_id`, `phase`)"
        const val CREATE_BINDINGS =
            "CREATE TABLE IF NOT EXISTS `bindings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`conversation_id` INTEGER NOT NULL, `kind` TEXT NOT NULL, `ref_id` INTEGER NOT NULL, " +
                "`enabled` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                "FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        const val INDEX_BINDINGS_CONVERSATION =
            "CREATE INDEX IF NOT EXISTS `index_bindings_conversation_id` ON `bindings` (`conversation_id`)"
        const val INDEX_BINDINGS_KIND =
            "CREATE INDEX IF NOT EXISTS `index_bindings_conversation_id_kind` " +
                "ON `bindings` (`conversation_id`, `kind`)"
        const val CREATE_MEMORIES =
            "CREATE TABLE IF NOT EXISTS `memories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`conversation_id` INTEGER NOT NULL, `subject` TEXT NOT NULL, `relation` TEXT NOT NULL, " +
                "`object_text` TEXT NOT NULL, `memory_type` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`source_message_id` INTEGER, `raw_text` TEXT NOT NULL, `importance` REAL NOT NULL, " +
                "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        const val INDEX_MEMORIES_CONVERSATION =
            "CREATE INDEX IF NOT EXISTS `index_memories_conversation_id` ON `memories` (`conversation_id`)"
        const val COPY_WORLD_BOOK_BINDINGS =
            "INSERT INTO `bindings` (`conversation_id`, `kind`, `ref_id`, `enabled`, `position`) " +
                "SELECT c.`id`, 'world_book', " +
                "(SELECT w.`id` FROM `world_books` w WHERE w.`character_id` = c.`character_id` LIMIT 1), " +
                "1, 0 FROM `conversations` c " +
                "WHERE EXISTS (SELECT 1 FROM `world_books` w WHERE w.`character_id` = c.`character_id`)"
    }
}
