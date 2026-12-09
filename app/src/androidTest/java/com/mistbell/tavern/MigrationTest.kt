package com.mistbell.tavern

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.Migrations
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 迁移测试：v1 → v2 必须保住旧数据，并建出新表。
 *
 * 用 MigrationTestHelper：它会拿导出的 schema 做结构校验，
 * 迁移 SQL 与实体定义对不上会直接失败。
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper: MigrationTestHelper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            AppDatabase::class.java.canonicalName,
            FrameworkSQLiteOpenHelperFactory(),
        )

    @Test
    fun migratesFromVersion1To2() {
        val created = helper.createDatabase(TEST_DB, 1)
        created.execSQL("INSERT INTO settings (`key`, `value`) VALUES ('ui_mode', 'simple')")
        created.close()

        val migrated = helper.runMigrationsAndValidate(TEST_DB, 2, true, Migrations.MIGRATION_1_2)

        migrated.query("SELECT value FROM settings WHERE `key` = 'ui_mode'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("simple", cursor.getString(0))
        }
        migrated.query("SELECT COUNT(*) FROM characters").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migratesFromVersion2To3() {
        val created = helper.createDatabase(TEST_DB, 2)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '林岚', '{}', 0, 0)",
        )
        created.execSQL(
            "INSERT INTO providers (`id`, `name`, `base_url`, `model`, `enabled`, `created_at`) " +
                "VALUES (1, '测试', 'https://example.invalid/v1', 'test-model', 1, 0)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(TEST_DB, 3, true, Migrations.MIGRATION_2_3)

        migrated.query("SELECT name FROM characters WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("林岚", cursor.getString(0))
        }
        migrated.query("SELECT context_tokens FROM providers WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(ProviderEntity.DEFAULT_CONTEXT_TOKENS, cursor.getInt(0))
        }
        migrated.query("SELECT COUNT(*) FROM world_books").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migratesFromVersion3To4() {
        val created = helper.createDatabase(TEST_DB, 3)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '林岚', '{}', 0, 0)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(TEST_DB, 4, true, Migrations.MIGRATION_3_4)

        migrated.query("SELECT name, portrait_key FROM characters WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("林岚", cursor.getString(0))
            assertTrue(cursor.isNull(1))
        }
        migrated.close()
    }

    /**
     * 旧库里已经有会话、消息和世界书。补立绘标识必须是更新，不能整行替换。
     * 替换会先删掉角色行，这三张表会跟着级联清空。
     */
    @Test
    fun assignPortraitKeyOnMigratedLibraryKeepsChatAndWorldBook() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            context.deleteDatabase(ASSIGN_DB)
            try {
                val database = openMigratedLibrary()
                try {
                    assertForeignKeysOn(database)
                    val characters = CharacterRepository(database.characterDao())
                    assertTrue(characters.assignPortraitKey(LIN_ID, PORTRAIT_KEY))
                    assertLinUnchanged(database)
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM conversations WHERE character_id = 1"))
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM messages"))
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM world_books WHERE character_id = 1"))
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM conversations WHERE character_id = 2"))
                    assertFalse(characters.assignPortraitKey(LIN_ID, OTHER_KEY))
                    assertLinUnchanged(database)
                    database.characterDao().upsert(replacedOther())
                    assertEquals(0, count(database, "SELECT COUNT(*) FROM conversations WHERE character_id = 2"))
                    assertLinUnchanged(database)
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM conversations WHERE character_id = 1"))
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM messages"))
                    assertEquals(1, count(database, "SELECT COUNT(*) FROM world_books WHERE character_id = 1"))
                } finally {
                    database.close()
                }
            } finally {
                context.deleteDatabase(ASSIGN_DB)
            }
        }

    private fun openMigratedLibrary(): AppDatabase {
        val created = helper.createDatabase(ASSIGN_DB, 3)
        insertOldLibrary(created)
        created.close()
        val migrated = helper.runMigrationsAndValidate(ASSIGN_DB, 4, true, Migrations.MIGRATION_3_4)
        migrated.close()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return AppDatabase.build(context, ASSIGN_DB)
    }

    @Test
    fun migratesFromVersion4To5ChainsMessagesAndBindsWorldBook() {
        val created = helper.createDatabase(MEMORY_DB, 4)
        created.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '店员', '{}', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '夜谈', 1, 1)",
        )
        created.execSQL(
            "INSERT INTO messages (`id`, `conversation_id`, `role`, `content`, `created_at`) " +
                "VALUES (1, 1, 'user', '早', 10)",
        )
        created.execSQL(
            "INSERT INTO messages (`id`, `conversation_id`, `role`, `content`, `created_at`) " +
                "VALUES (2, 1, 'assistant', '嗯', 11)",
        )
        created.execSQL(
            "INSERT INTO world_books (`id`, `character_id`, `book_json`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '{}', 1, 1)",
        )
        created.close()

        val migrated = helper.runMigrationsAndValidate(MEMORY_DB, 5, true, Migrations.MIGRATION_4_5)

        migrated.query("SELECT parent_id FROM messages WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
        }
        migrated.query("SELECT parent_id FROM messages WHERE id = 2").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.query("SELECT active_leaf_message_id, memory_enabled FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
            assertTrue(cursor.isNull(1))
        }
        migrated.query("SELECT kind, ref_id, enabled FROM bindings").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("world_book", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals(1, cursor.getInt(2))
        }
    }

    private fun insertOldLibrary(database: SupportSQLiteDatabase) {
        database.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (1, '林岚', '{}', 1, 2)",
        )
        database.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '夜谈', 3, 4)",
        )
        database.execSQL(
            "INSERT INTO messages (`id`, `conversation_id`, `role`, `content`, `trace_json`, `created_at`) " +
                "VALUES (1, 1, 'user', '还记得吗', NULL, 5)",
        )
        database.execSQL(
            "INSERT INTO world_books (`id`, `character_id`, `book_json`, `created_at`, `updated_at`) " +
                "VALUES (1, 1, '{\"entries\":[]}', 6, 7)",
        )
        database.execSQL(
            "INSERT INTO characters (`id`, `name`, `card_json`, `created_at`, `updated_at`) " +
                "VALUES (2, '别人', '{}', 0, 0)",
        )
        database.execSQL(
            "INSERT INTO conversations (`id`, `character_id`, `title`, `created_at`, `updated_at`) " +
                "VALUES (2, 2, '旁支', 0, 0)",
        )
    }

    private fun replacedOther() =
        CharacterEntity(
            id = 2,
            name = "别人",
            cardJson = "{}",
            createdAt = 0,
            updatedAt = 0,
            portraitKey = "replaced",
        )

    private fun assertForeignKeysOn(database: AppDatabase) {
        database.openHelper.writableDatabase.query("PRAGMA foreign_keys").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
    }

    private fun assertLinUnchanged(database: AppDatabase) {
        database.openHelper.writableDatabase.query(
            "SELECT name, card_json, portrait_key FROM characters WHERE id = 1",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("林岚", cursor.getString(0))
            assertEquals("{}", cursor.getString(1))
            assertEquals(PORTRAIT_KEY, cursor.getString(2))
        }
        database.openHelper.writableDatabase.query("SELECT content FROM messages WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("还记得吗", cursor.getString(0))
        }
        database.openHelper.writableDatabase.query(
            "SELECT book_json FROM world_books WHERE character_id = 1",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("{\"entries\":[]}", cursor.getString(0))
        }
    }

    private fun count(
        database: AppDatabase,
        sql: String,
    ): Int {
        database.openHelper.writableDatabase.query(sql).use { cursor ->
            assertTrue(cursor.moveToFirst())
            return cursor.getInt(0)
        }
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        const val ASSIGN_DB = "portrait-assign.db"
        const val MEMORY_DB = "memory-migration.db"
        const val LIN_ID = 1L
        const val PORTRAIT_KEY = "portrait-key"
        const val OTHER_KEY = "other-key"
    }
}
