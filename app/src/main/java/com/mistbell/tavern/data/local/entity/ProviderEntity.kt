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
    /** 模型的上下文长度，给世界书的 token 预算用。 */
    @ColumnInfo(name = "context_tokens") val contextTokens: Int = DEFAULT_CONTEXT_TOKENS,
) {
    companion object {
        /**
         * 没填时的上下文长度。Migration2To3 的 SQL 里写不了 Kotlin 常量，
         * 所以那边也写死 8192——改这里就要一起改那边。
         */
        const val DEFAULT_CONTEXT_TOKENS = 8192
    }
}
