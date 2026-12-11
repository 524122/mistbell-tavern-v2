package com.mistbell.tavern.data.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 把模型输出收成事实或对照。
 *
 * 格式不对就当没抽出：调用失败或废话不能改旧记忆。
 */
object ExtractParser {
    private val json = Json { ignoreUnknownKeys = true }

    private const val DEFAULT_IMPORTANCE = 0.6

    fun facts(
        raw: String,
        sourceMessageId: Long?,
    ): List<MemoryFact> {
        val array = root(raw)?.get("facts") ?: return emptyList()
        return runCatching { array.jsonArray }.getOrNull().orEmpty().mapNotNull { element ->
            runCatching { factOf(element.jsonObject, sourceMessageId) }.getOrNull()
        }
    }

    fun links(raw: String): List<Pair<Int, Int>> {
        val items = root(raw)?.get("links")?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
        return items.mapNotNull { element -> runCatching { linkOf(element.jsonObject) }.getOrNull() }
    }

    private fun factOf(
        obj: JsonObject,
        sourceMessageId: Long?,
    ): MemoryFact? {
        val subject = text(obj, "subject")
        val relation = text(obj, "relation").ifBlank { "other" }
        val objectText = text(obj, "object")
        if (subject.isBlank() || objectText.isBlank()) return null
        val importance = obj["importance"]?.jsonPrimitive?.doubleOrNull ?: DEFAULT_IMPORTANCE
        return MemoryFact(
            id = 0,
            subject = subject,
            relation = relation,
            objectText = objectText,
            type = text(obj, "type").ifBlank { relation },
            status = FactStatus.ACTIVE,
            sourceMessageId = sourceMessageId,
            rawText = text(obj, "raw"),
            importance = importance,
        )
    }

    private fun linkOf(obj: JsonObject): Pair<Int, Int>? {
        val fresh = obj["new"]?.jsonPrimitive?.content?.toIntOrNull()
        val old = obj["replaces"]?.jsonPrimitive?.content?.toIntOrNull()
        if (fresh == null || old == null) return null
        return fresh to old
    }

    private fun root(raw: String): JsonObject? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val parsed = runCatching { json.parseToJsonElement(raw.substring(start, end + 1)) }.getOrNull()
        return runCatching { parsed?.jsonObject }.getOrNull()
    }

    private fun text(
        obj: JsonObject,
        key: String,
    ): String {
        val primitive = obj[key] as? JsonPrimitive ?: return ""
        // content 对 null、数字和布尔同样读得出文本，null 会变成 "null"：这种值不能当事实用。
        return if (primitive.isString) primitive.content.trim() else ""
    }
}
