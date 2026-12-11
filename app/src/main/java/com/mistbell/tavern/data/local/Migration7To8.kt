package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val FROM_VERSION = 7
private const val TO_VERSION = 8

/**
 * v7 → v8：会话要不要进入玩法，单独记一列。
 *
 * 普通聊天是默认。旧会话升级后玩法保持关闭，提示词不带状态和判定。
 */
class Migration7To8 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(ADD_PLAY_ENABLED)
    }

    private companion object {
        const val ADD_PLAY_ENABLED =
            "ALTER TABLE `conversations` ADD COLUMN `play_enabled` INTEGER NOT NULL DEFAULT 0"
    }
}
