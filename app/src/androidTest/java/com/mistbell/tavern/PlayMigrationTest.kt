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

    private companion object {
        const val DATABASE = "play-migration"
        const val DATABASE_V6 = "play-migration-6"
        const val DATABASE_V7 = "play-migration-7"
    }
}
