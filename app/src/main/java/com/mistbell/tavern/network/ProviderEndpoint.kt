package com.mistbell.tavern.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 提供商地址在保存时就要能被 OkHttp 接受。
 *
 * 非法地址要等到发送、密钥也填了，才会在构建请求时抛出 IllegalArgumentException。
 */
object ProviderEndpoint {
    fun accepts(baseUrl: String): Boolean = baseUrl.trim().toHttpUrlOrNull() != null
}
