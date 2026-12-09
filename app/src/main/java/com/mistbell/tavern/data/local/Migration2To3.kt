package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 迁移的起止版本：写成常量，免得版本号被 detekt 当成魔法数字。 */
private const val FROM_VERSION = 2
private const val TO_VERSION = 3

/**
 * v2 → v3：加世界书表，给提供商补上下文长度。
 *
 * 只建表、不搬数据：v2 的角色卡把 character_book 原样留在 card_json 里，
 * 首次用到某张卡时由 WorldBookRepository.ensureForCharacter 物化进表。
 * 迁移里做 JSON 抽取既难写又难测，懒回填还能覆盖"卡是后来重新导入的"这种情况。
 */
class Migration2To3 : Migration(FROM_VERSION, TO_VERSION) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(CREATE_WORLD_BOOKS)
        db.execSQL(INDEX_WORLD_BOOKS)
        db.execSQL(ADD_PROVIDER_CONTEXT_TOKENS)
    }

    private companion object {
        val CREATE_WORLD_BOOKS =
            """
            CREATE TABLE IF NOT EXISTS `world_books` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `character_id` INTEGER,
                `book_json` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`character_id`) REFERENCES `characters`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()

        val INDEX_WORLD_BOOKS =
            """
            CREATE INDEX IF NOT EXISTS `index_world_books_character_id`
            ON `world_books` (`character_id`)
            """.trimIndent()

        /**
         * 默认值与 ProviderEntity.DEFAULT_CONTEXT_TOKENS 必须一致：
         * SQL 里写不了 Kotlin 常量，改一处就要改另一处。
         */
        const val ADD_PROVIDER_CONTEXT_TOKENS =
            "ALTER TABLE `providers` ADD COLUMN `context_tokens` INTEGER NOT NULL DEFAULT 8192"
    }
}
