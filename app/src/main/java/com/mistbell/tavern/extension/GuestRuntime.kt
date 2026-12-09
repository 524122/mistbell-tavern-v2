package com.mistbell.tavern.extension

import kotlinx.serialization.json.JsonObject

/** 扩展包在清单里的身份。运行时只凭这个加载，不凭文件路径执行任意代码。 */
data class ExtensionPackage(
    val id: String,
    val version: String,
)

data class Limits(
    val maxTokensPerTurn: Int,
    val maxMillisPerCall: Int,
    val maxMemoryPages: Int,
)

/**
 * 扩展进核心的唯一门。
 *
 * 请求和响应都是 JSON，换运行时不改契约。当前没有通过 minSdk 26 的运行时探针，
 * [RejectedRuntime] 拒绝加载，避免把未验证的 WebAssembly 运行时放进依赖。
 */
interface GuestRuntime {
    fun load(pkg: ExtensionPackage): Guest

    interface Guest {
        fun invoke(
            entry: String,
            request: JsonObject,
            limits: Limits,
        ): JsonObject

        fun close()
    }
}

object RejectedRuntime : GuestRuntime {
    override fun load(pkg: ExtensionPackage): GuestRuntime.Guest {
        error(ExtensionGate.SPIKE_REASON)
    }
}
