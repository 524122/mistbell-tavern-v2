package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.entity.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingsRepository(private val dao: SettingsDao) {
    fun observeString(
        key: String,
        default: String? = null,
    ): Flow<String?> = dao.observeValue(key).map { it ?: default }

    suspend fun getString(
        key: String,
        default: String? = null,
    ): String? = dao.getValue(key) ?: default

    suspend fun putString(
        key: String,
        value: String,
    ) {
        dao.upsert(SettingEntity(key = key, value = value))
    }

    suspend fun remove(key: String) {
        dao.deleteByKey(key)
    }
}
