package com.mistbell.tavern.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * Room 数据库。
 *
 * 两条从旧仓库带过来的规矩：
 * - `exportSchema = true`，每个版本都要有迁移与迁移测试；
 * - 不使用 `fallbackToDestructiveMigration`——升级遗漏迁移时它会静默清空整库。
 */
@Database(
    entities = [
        SettingEntity::class,
        CharacterEntity::class,
        ProviderEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        WorldBookEntity::class,
        LedgerEntity::class,
        BindingEntity::class,
        MemoryEntity::class,
        PlayEntryEntity::class,
        StoryBindingEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao

    abstract fun characterDao(): CharacterDao

    abstract fun providerDao(): ProviderDao

    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    abstract fun worldBookDao(): WorldBookDao

    abstract fun ledgerDao(): LedgerDao

    abstract fun bindingDao(): BindingDao

    abstract fun memoryDao(): MemoryDao

    abstract fun playDao(): PlayDao

    companion object {
        const val NAME = "mistbell.db"

        /**
         * [name] 缺省是用户的库。测试传自己的名字，避免打开或删掉 [NAME]。
         */
        fun build(
            context: Context,
            name: String = NAME,
        ): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(
                    Migrations.MIGRATION_1_2,
                    Migrations.MIGRATION_2_3,
                    Migrations.MIGRATION_3_4,
                    Migrations.MIGRATION_4_5,
                    Migrations.MIGRATION_5_6,
                    Migrations.MIGRATION_6_7,
                    Migrations.MIGRATION_7_8,
                    Migrations.MIGRATION_8_9,
                )
                .build()
    }
}
