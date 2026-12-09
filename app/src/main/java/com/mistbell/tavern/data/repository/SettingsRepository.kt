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

    /**
     * 用户昵称，{{user}} 宏要用。
     *
     * 没存过就回落到 [DEFAULT_USER_NAME]：提示词里出现空名字会把"你好，{{user}}"变成"你好，"，
     * 比一个占位名字更糟。存的是 settings 表的键值，不需要迁移。
     */
    suspend fun getUserName(): String = storedUserName() ?: DEFAULT_USER_NAME

    fun observeUserName(): Flow<String> =
        observeString(KEY_USER_NAME).map { name ->
            name?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_NAME
        }

    /** 写昵称：两端空白去掉；写成空串等于清空，回落到默认名。 */
    suspend fun setUserName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) remove(KEY_USER_NAME) else putString(KEY_USER_NAME, trimmed)
    }

    private suspend fun storedUserName(): String? = getString(KEY_USER_NAME)?.takeIf { it.isNotBlank() }

    /**
     * 新会话要不要开记忆。
     *
     * 键写成 "0" 才关。没存过、或写成别的值，都开。
     * 已经存在的会话不读这个键，避免设置一改就把旧对话翻开。
     */
    suspend fun memoryEnabledByDefault(): Boolean = getString(KEY_MEMORY) != OFF

    companion object {
        const val KEY_USER_NAME = "user_name"

        const val KEY_MEMORY = "memory_enabled"

        private const val OFF = "0"

        /** 默认昵称：与酒馆默认 persona 名一致（这一条没在真实酒馆里核实）。 */
        const val DEFAULT_USER_NAME = "User"
    }
}
