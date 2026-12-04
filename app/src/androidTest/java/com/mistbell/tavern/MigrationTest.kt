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

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
