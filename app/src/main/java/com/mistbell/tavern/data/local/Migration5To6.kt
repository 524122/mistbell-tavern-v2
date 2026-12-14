package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val FROM_VERSION = 5
private const val TO_VERSION = 6

/**
 * v5 → v6：玩法状态和判定。
 *
 * 只建空表。升级上来的会话没有行，界面按默认值显示，提示词先不注入，
 * 直到规则或玩家写下第一笔。
 */
class Migration5To6 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(CREATE_PLAY_ENTRIES)
        db.execSQL(INDEX_PLAY_CONVERSATION)
    }

    private companion object {
        const val CREATE_PLAY_ENTRIES =
            "CREATE TABLE IF NOT EXISTS `play_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`conversation_id` INTEGER NOT NULL, `kind` TEXT NOT NULL, `path` TEXT NOT NULL, " +
                "`value_text` TEXT NOT NULL, `writer` TEXT NOT NULL, `reason` TEXT NOT NULL, " +
                "`turn_id` INTEGER NOT NULL, `locked` INTEGER NOT NULL, `retired` INTEGER NOT NULL, " +
                "`roll` INTEGER NOT NULL, `difficulty` INTEGER NOT NULL, `modifier` INTEGER NOT NULL, " +
                "`success` INTEGER NOT NULL, `schema_version` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, " +
                "FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
        const val INDEX_PLAY_CONVERSATION =
            "CREATE INDEX IF NOT EXISTS `index_play_entries_conversation_id` ON `play_entries` (`conversation_id`)"
    }
}
