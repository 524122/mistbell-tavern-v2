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
 * 扩展进核心的唯一门。未交付：这不是可用的沙箱宿主。
 *
 * 当前只有这份接口、[ExtensionGate] 的响应校验，以及 [RejectedRuntime] 的默认拒载。
 * 没有包管理，也没有在 minSdk 26 上跑过的运行时。请求和响应都是 JSON，换运行时不改契约。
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

/** 未交付。加载一律失败，避免把未验证的运行时放进依赖。 */
object RejectedRuntime : GuestRuntime {
    override fun load(pkg: ExtensionPackage): GuestRuntime.Guest {
        error(ExtensionGate.SPIKE_REASON)
    }
}
