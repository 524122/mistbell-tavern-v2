package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mistbell.tavern.data.local.entity.SettingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun getValue(key: String): String?

    /** 观察单个键：设置页改值后界面能即时重组，不需要重启（旧仓库 M1-2 的教训）。 */
    @Query("SELECT value FROM settings WHERE `key` = :key")
    fun observeValue(key: String): Flow<String?>

    @Upsert
    suspend fun upsert(entity: SettingEntity)

    @Query("DELETE FROM settings WHERE `key` = :key")
    suspend fun deleteByKey(key: String)

    /** 全部公开设置。导出备份时用；密钥不在这里，它在系统 Keystore 里。 */
    @Query("SELECT * FROM settings ORDER BY `key` ASC")
    suspend fun listAll(): List<SettingEntity>

    /**
     * 清空设置。覆盖恢复时用。
     *
     * 设置表没有外键，删角色带不走它，只能自己清。
     */
    @Query("DELETE FROM settings")
    suspend fun deleteAll()
}
