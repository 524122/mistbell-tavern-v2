package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val FROM_VERSION = 8
private const val TO_VERSION = 9

/**
 * v8 → v9：玩法行加路径锚点，新增会话与故事的绑定表。
 *
 * 旧玩法行锚点为空，表示会话根，对整条会话生效；旧会话的 play_enabled 与判定状态原样保留。
 */
class Migration8To9 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(ADD_ANCHOR)
        db.execSQL(CREATE_STORY_BINDINGS)
    }

    private companion object {
        const val ADD_ANCHOR = "ALTER TABLE `play_entries` ADD COLUMN `anchor_message_id` INTEGER"
        const val CREATE_STORY_BINDINGS =
            "CREATE TABLE IF NOT EXISTS `story_bindings` (" +
                "`conversation_id` INTEGER NOT NULL, " +
                "`story_id` TEXT NOT NULL, " +
                "`story_version` INTEGER NOT NULL, " +
                "`story_digest` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, " +
                "PRIMARY KEY(`conversation_id`), " +
                "FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )"
    }
}
