package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.math.roundToInt

/**
 * 世界书的规范化导出。
 *
 * 为什么不能原样回写：酒馆读卡走 convertCharacterBook，只认 keys / secondary_keys /
 * enabled / insertion_order 这些规范字段名，entries 必须是数组。写成老键名（key / disable）
 * 或数字 position，酒馆读回会丢触发词并把条目全判禁用；entries 是对象还会直接 TypeError。
 */
object WorldBookJson {
    private const val PERCENT = 100.0

    /** 卡内嵌 character_book 的形状：entries 是数组。 */
    fun book(worldBook: WorldBook): JsonObject {
        return buildJsonObject {
            worldBook.extras?.forEach { (key, value) -> put(key, value) }
            put("name", JsonPrimitive(worldBook.name))
            put("description", JsonPrimitive(worldBook.description))
            worldBook.scanDepth?.let { put("scan_depth", JsonPrimitive(it)) }
            worldBook.tokenBudget?.let { put("token_budget", JsonPrimitive(it)) }
            worldBook.recursiveScanning?.let { put("recursive_scanning", JsonPrimitive(it)) }
            put("entries", JsonArray(worldBook.entries.map { entryJson(it) }))
        }
    }

    fun bookJson(worldBook: WorldBook): String = book(worldBook).toString()

    private fun entryJson(item: WorldBookEntry): JsonObject {
        return buildJsonObject {
            item.extras?.forEach { (key, value) -> put(key, value) }
            put("uid", JsonPrimitive(item.uid))
            put("comment", JsonPrimitive(item.comment))
            put("content", JsonPrimitive(item.content))
            put("keys", JsonArray(item.keys.map { JsonPrimitive(it) }))
            put("secondary_keys", JsonArray(item.secondaryKeys.map { JsonPrimitive(it) }))
            put("enabled", JsonPrimitive(item.enabled))
            put("constant", JsonPrimitive(item.constant))
            put("insertion_order", JsonPrimitive(item.insertionOrder))
            item.positionNumeric?.let { put("position", JsonPrimitive(positionSpecName(it))) }
            put("selective", JsonPrimitive(item.selective))
            put("selectiveLogic", JsonPrimitive(item.selectiveLogic.numeric))
            put("useProbability", JsonPrimitive(item.useProbability))
            extensionsJson(item)?.let { put("extensions", it) }
        }
    }

    /** extensions 里只写规范化过的键，其余原样带出；一个都没有就不写这个字段。 */
    private fun extensionsJson(item: WorldBookEntry): JsonObject? {
        val known =
            buildJsonObject {
                item.extensionExtras?.forEach { (key, value) -> put(key, value) }
                item.positionNumeric?.let { put("position", JsonPrimitive(it)) }
                put("probability", JsonPrimitive((item.probability * PERCENT).roundToInt()))
                item.depth?.let { put("depth", JsonPrimitive(it)) }
                item.role?.let { put("role", JsonPrimitive(it)) }
                item.caseSensitive?.let { put("case_sensitive", JsonPrimitive(it)) }
                item.matchWholeWords?.let { put("match_whole_words", JsonPrimitive(it)) }
                item.scanDepth?.let { put("scan_depth", JsonPrimitive(it)) }
                item.ignoreBudget?.let { put("ignore_budget", JsonPrimitive(it)) }
            }
        return if (known.isEmpty()) null else known
    }

    private fun positionSpecName(numeric: Int): String = WorldBookPosition.fromNumeric(numeric).specName
}
