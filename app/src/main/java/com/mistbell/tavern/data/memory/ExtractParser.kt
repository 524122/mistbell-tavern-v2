package com.mistbell.tavern.data.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
        val rawText = text(obj, "raw")
        // 问句不是已经成立的事实：模型有时把「林岚现在还喜欢春雨吗？」原样抽成一条事实。
        val usable =
            subject.isNotBlank() &&
                objectText.isNotBlank() &&
                !questionShaped(rawText) &&
                !questionShaped(objectText)
        if (!usable) return null
        val importance = obj["importance"]?.jsonPrimitive?.doubleOrNull ?: DEFAULT_IMPORTANCE
        return MemoryFact(
            id = 0,
            subject = subject,
            relation = relation,
            objectText = objectText,
            type = normalizeType(text(obj, "type"), relation),
            status = FactStatus.ACTIVE,
            sourceMessageId = sourceMessageId,
            rawText = rawText,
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
    ): String = obj[key]?.jsonPrimitive?.content?.trim().orEmpty()

    private fun questionShaped(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.endsWith("？") || trimmed.endsWith("?") || trimmed.contains("吗？") || trimmed.contains("吗?")
    }

    /**
     * 模型给的 type 很碎（同一批录制里出现 22 种）。选择器按类型轮转，
     * 类型越碎每类每轮只轮得到一条，24 条候选上限就被耗光。这里归并成 5 个稳定桶。
     */
    private fun normalizeType(
        type: String,
        relation: String,
    ): String {
        val kind = type.trim().lowercase()
        val rel = relation.trim().lowercase()
        return when {
            kind.contains("preference") || rel in PREFERENCE_RELATIONS || rel.contains("prefer") -> "preference"
            kind in BELONGING || rel in BELONGING -> "belonging"
            kind in WORK || rel.contains("work") || rel.contains("job") -> "work"
            kind in PLACE || rel in PLACE -> "place"
            else -> "other"
        }
    }

    private val PREFERENCE_RELATIONS = setOf("likes", "dislikes")
    private val BELONGING =
        setOf("possession", "pet", "personal_item", "owns", "has", "carries", "keeps", "holds", "has_item")
    private val WORK = setOf("occupation", "employment")
    private val PLACE = setOf("location", "located_at", "lives_at")
}
