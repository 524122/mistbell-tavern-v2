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

    private companion object {
        const val DATABASE = "play-migration"
    }
}
