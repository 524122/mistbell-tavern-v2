package com.mistbell.tavern

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.Migrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v5 → v6 只加玩法表。旧会话还在，玩法表是空的，默认值由读的时候补。
 */
@RunWith(AndroidJUnit4::class)
class PlayMigrationTest {
    @get:Rule
    val helper: MigrationTestHelper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            AppDatabase::class.java.canonicalName,
            FrameworkSQLiteOpenHelperFactory(),
        )

    @Test
    fun migratesFromVersion5To6LeavesPlayEmpty() {
        val created = helper.createDatabase(DATABASE, 5)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '店员', '{}', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '夜谈', 1, 1)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(DATABASE, 6, true, Migrations.MIGRATION_5_6)

        migrated.query("SELECT COUNT(*) FROM play_entries").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.query("SELECT title FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("夜谈", cursor.getString(0))
        }
        migrated.close()
    }

    @Test
    fun migratesFromVersion6To7LeavesOldChecksUnpending() {
        val created = helper.createDatabase(DATABASE_V6, 6)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '店员', '{}', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '夜谈', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO play_entries (`conversation_id`, `kind`, `path`, `value_text`, `writer`, `reason`, " +
                "`turn_id`, `locked`, `retired`, `roll`, `difficulty`, `modifier`, `success`, " +
                "`schema_version`, `updated_at`) " +
                "VALUES (1, 'check', '', '体力 80 改为 70。', '', '', 1, 0, 0, 4, 12, 8, 0, 1, 1)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(DATABASE_V6, 7, true, Migrations.MIGRATION_6_7)

        migrated.query("SELECT value_text, pending_prompt FROM play_entries WHERE kind = 'check'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("体力 80 改为 70。", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
        }
        migrated.close()
    }

    @Test
    fun migratesFromVersion7To8LeavesPlayOff() {
        val created = helper.createDatabase(DATABASE_V7, 7)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '店员', '{}', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '夜谈', 1, 1)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(DATABASE_V7, 8, true, Migrations.MIGRATION_7_8)

        migrated.query("SELECT title, play_enabled FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("夜谈", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
        }
        migrated.close()
    }

    /** 旧玩法行锚点为空（会话根），play_enabled 与待叙述判定原样保留，不自动绑定故事。 */
    @Test
    fun migratesFromVersion8To9KeepsLegacyRowsAtTheRoot() {
        val created = helper.createDatabase(DATABASE_V8, 8)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '店员', '{}', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`, `play_enabled`) " +
                "VALUES (1, 1, '夜谈', 1, 1, 1)",
        )
        created.execSQL(
            "INSERT INTO play_entries (`conversation_id`, `kind`, `path`, `value_text`, `writer`, `reason`, " +
                "`turn_id`, `locked`, `retired`, `roll`, `difficulty`, `modifier`, `success`, " +
                "`schema_version`, `updated_at`, `pending_prompt`) " +
                "VALUES (1, 'cell', 'vigor', '70', 'RULE', '规则', 1, 0, 0, 0, 0, 0, 0, 1, 1, 0)",
        )
        created.execSQL(
            "INSERT INTO play_entries (`conversation_id`, `kind`, `path`, `value_text`, `writer`, `reason`, " +
                "`turn_id`, `locked`, `retired`, `roll`, `difficulty`, `modifier`, `success`, " +
                "`schema_version`, `updated_at`, `pending_prompt`) " +
                "VALUES (1, 'check', '', '体力 80 改为 70。', '', '', 7, 0, 0, 4, 12, 8, 0, 1, 1, 1)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(DATABASE_V8, 9, true, Migrations.MIGRATION_8_9)

        migrated.query("SELECT play_enabled FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.query(
            "SELECT kind, value_text, anchor_message_id, pending_prompt FROM play_entries ORDER BY id",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("cell", cursor.getString(0))
            assertEquals("70", cursor.getString(1))
            assertTrue(cursor.isNull(2))
            assertEquals(0, cursor.getInt(3))
            assertTrue(cursor.moveToNext())
            assertEquals("check", cursor.getString(0))
            assertEquals("体力 80 改为 70。", cursor.getString(1))
            assertTrue(cursor.isNull(2))
            assertEquals(1, cursor.getInt(3))
        }
        migrated.query("SELECT COUNT(*) FROM story_bindings").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    private companion object {
        const val DATABASE = "play-migration"
        const val DATABASE_V6 = "play-migration-6"
        const val DATABASE_V7 = "play-migration-7"
        const val DATABASE_V8 = "play-migration-8"
    }
}
