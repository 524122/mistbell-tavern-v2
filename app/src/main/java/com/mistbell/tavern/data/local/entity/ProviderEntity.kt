package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 提供商配置（模型接口地址与模型名）。
 *
 * API key 不进 Room：它由 data.secure.SecretStore 放在 Android Keystore 里，
 * 库里只留一条配置记录。
 */
@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "base_url") val baseUrl: String,
    val model: String,
    val enabled: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
