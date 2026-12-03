package com.mistbell.tavern.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.entity.SettingEntity

/**
 * 新仓库从 schema v1 起步。
 *
 * 两条从旧仓库带过来的规矩：
 * - `exportSchema = true`，每个版本都要有迁移与迁移测试；
 * - 不使用 `fallbackToDestructiveMigration`——升级遗漏迁移时它会静默清空整库。
 */
@Database(
    entities = [SettingEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao

    companion object {
        const val NAME = "mistbell.db"

        fun build(context: Context): AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, NAME).build()
    }
}
