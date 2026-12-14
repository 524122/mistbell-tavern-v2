package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val FROM_VERSION = 6
private const val TO_VERSION = 7

/**
 * v6 → v7：判定要不要进入下一轮提示词，单独记一列。
 *
 * 旧判定默认 0。升级之后不再把已经叙述过的扣体力说明反复塞进提示词。
 * 界面仍读最近一次判定，不靠这一列。
 */
class Migration6To7 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(ADD_PENDING_PROMPT)
    }

    private companion object {
        const val ADD_PENDING_PROMPT =
            "ALTER TABLE `play_entries` ADD COLUMN `pending_prompt` INTEGER NOT NULL DEFAULT 0"
    }
}
