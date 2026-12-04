package com.mistbell.tavern.data.prompt

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 一次装配的注入溯源。
 *
 * 为什么要有它：上下文被截断之后，用户常常说不清"模型当时到底看到了什么"。
 * 这份溯源跟着消息一起落库，随时能回看每一段从哪来。
 */
@Serializable
data class InjectionTrace(
    val segments: List<PromptSegment>,
) {
    fun toJson(): String = json.encodeToString(this)

    /** 真正进了提示词的 token 合计；没注入的段（injected = false）不计入。 */
    fun totalTokens(): Int = injectedSegments().sumOf { it.tokens }

    fun injectedSegments(): List<PromptSegment> = segments.filter { it.injected }

    /** 命中了却没注入的段（目前只有世界书超预算）。 */
    fun droppedSegments(): List<PromptSegment> = segments.filterNot { it.injected }

    fun summary(): String = segments.size.toString() + " 段 · 约 " + totalTokens() + " token"

    companion object {
        private val json = Json { encodeDefaults = true }
        private val serializer = InjectionTrace.serializer()

        fun fromJson(raw: String): InjectionTrace? = runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
    }
}
