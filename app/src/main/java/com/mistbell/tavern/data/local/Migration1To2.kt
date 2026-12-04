package com.mistbell.tavern.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 → v2：加角色、提供商、会话、消息四张表。
 *
 * 用具名类而不是匿名对象：迁移实例要作为常量暴露给 AppDatabase，
 * 具名类的类型信息更完整，KSP 侧解析得更稳。
 *
 * 注：这里最早写成匿名对象时 KSP 报过 MissingType，但改成具名类后同一个错误仍然出现，
 * 所以那次报错的真正原因尚未定位，不要拿"匿名对象"这条线索去排错。
 */
class Migration1To2 : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(CREATE_CHARACTERS)
        db.execSQL(CREATE_PROVIDERS)
        db.execSQL(CREATE_CONVERSATIONS)
        db.execSQL(INDEX_CONVERSATIONS)
        db.execSQL(CREATE_MESSAGES)
        db.execSQL(INDEX_MESSAGES)
    }

    private companion object {
        val CREATE_CHARACTERS =
            """
            CREATE TABLE IF NOT EXISTS `characters` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `card_json` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent()

        val CREATE_PROVIDERS =
            """
            CREATE TABLE IF NOT EXISTS `providers` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `base_url` TEXT NOT NULL,
                `model` TEXT NOT NULL,
                `enabled` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL
            )
            """.trimIndent()

        val CREATE_CONVERSATIONS =
            """
            CREATE TABLE IF NOT EXISTS `conversations` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `character_id` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`character_id`) REFERENCES `characters`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()

        val INDEX_CONVERSATIONS =
            """
            CREATE INDEX IF NOT EXISTS `index_conversations_character_id`
            ON `conversations` (`character_id`)
            """.trimIndent()

        val CREATE_MESSAGES =
            """
            CREATE TABLE IF NOT EXISTS `messages` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `conversation_id` INTEGER NOT NULL,
                `role` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `trace_json` TEXT,
                `created_at` INTEGER NOT NULL,
                FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()

        val INDEX_MESSAGES =
            """
            CREATE INDEX IF NOT EXISTS `index_messages_conversation_id`
            ON `messages` (`conversation_id`)
            """.trimIndent()
    }
}
