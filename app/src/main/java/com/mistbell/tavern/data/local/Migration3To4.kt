package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 迁移的起止版本：写成常量，免得版本号被 detekt 当成魔法数字。 */
private const val FROM_VERSION = 3
private const val TO_VERSION = 4

/**
 * v3 → v4：给角色补立绘标识。
 *
 * 列可空，旧行都是 null。文件还叫 `{id}.png` 的，SQL 看不见磁盘，留给启动时认领。
 * 标识不进 card_json：那份 JSON 会原样导出，这只是本机文件名。
 */
class Migration3To4 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(ADD_PORTRAIT_KEY)
    }

    private companion object {
        const val ADD_PORTRAIT_KEY = "ALTER TABLE `characters` ADD COLUMN `portrait_key` TEXT"
    }
}
