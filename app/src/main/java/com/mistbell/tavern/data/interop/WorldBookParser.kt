package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * 世界书解析：容错地读卡内嵌的 `character_book` 与独立世界书文件。
 *
 * 两种形状都见过（FOUNDATION 的实测结论）：
 * - 卡内嵌：entries 是数组，position 是字符串 before_char / after_char，
 *   真实数字位置、概率、深度在 extensions 里；
 * - 独立文件：entries 是按 uid 索引的对象，老字段名是 key / keysecondary / disable。
 *
 * 解析失败一律返回 null，交给调用方决定是提示还是跳过，不抛异常打断导入流程。
 */
object WorldBookParser {
    private const val PERCENT = 100.0

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    /** 书级被识别走的键，剩下的一律进 extras。 */
    private val BOOK_KEYS =
        setOf("name", "description", "scan_depth", "token_budget", "recursive_scanning", "entries")

    /**
     * 条目顶层被识别走的键，含老卡键名。
     *
     * extensions 必须算进来：它由 extensionExtras 单独承载，
     * 留在 extras 里会让导出写出两份 extensions，解析回来也就对不上。
     */
    private val ENTRY_KEYS =
        setOf(
            "uid", "comment", "content", "keys", "key", "secondary_keys", "keysecondary",
            "enabled", "disable", "constant", "insertion_order", "position",
            "selective", "selectiveLogic", "useProbability", "probability", "extensions",
        )

    /** extensions 里被识别走的键：两种拼写都算，酒馆的历史版本混着写。 */
    private val EXTENSION_KEYS =
        setOf(
            "position", "probability", "depth", "role",
            "case_sensitive", "caseSensitive",
            "match_whole_words", "matchWholeWords",
            "scan_depth", "scanDepth",
            "ignore_budget", "ignoreBudget",
            "useProbability",
        )

    fun parse(raw: String): WorldBook? {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        return parse(root)
    }

    fun parse(root: JsonObject): WorldBook {
        return WorldBook(
            name = root.jsonText("name") ?: "",
            description = root.jsonText("description") ?: "",
            scanDepth = root.jsonInt("scan_depth"),
            tokenBudget = root.jsonInt("token_budget"),
            recursiveScanning = root.jsonBool("recursive_scanning"),
            entries = entriesOf(root),
            extras = extrasOf(root, BOOK_KEYS),
        )
    }

    private fun entriesOf(root: JsonObject): List<WorldBookEntry> {
        return when (val raw = root["entries"]) {
            is JsonArray ->
                raw.mapIndexedNotNull { index, element ->
                    (element as? JsonObject)?.let { entryOf(it, index) }
                }
            is JsonObject ->
                raw.entries.mapNotNull { (key, value) ->
                    (value as? JsonObject)?.let { entryOf(it, key.toIntOrNull() ?: 0) }
                }
            else -> emptyList()
        }
    }

    private fun entryOf(
        obj: JsonObject,
        fallbackUid: Int,
    ): WorldBookEntry {
        val extensions = obj["extensions"] as? JsonObject
        // mistbell 留在 extensionExtras 里原样导出，这里只多读一份给匹配用。
        val mistbell = extensions.mistbellFields()
        return WorldBookEntry(
            uid = obj.jsonInt("uid") ?: fallbackUid,
            comment = obj.jsonText("comment") ?: "",
            content = obj.jsonText("content") ?: "",
            keys = obj.jsonStringList("keys", "key"),
            secondaryKeys = obj.jsonStringList("secondary_keys", "keysecondary"),
            enabled = enabledOf(obj),
            constant = obj.jsonBool("constant") ?: false,
            insertionOrder = obj.jsonInt("insertion_order") ?: 0,
            positionNumeric = positionNumericOf(obj, extensions),
            probability = probabilityOf(obj, extensions),
            useProbability = obj.jsonBool("useProbability") ?: extensions?.jsonBool("useProbability") ?: true,
            depth = extensions?.jsonInt("depth"),
            role = extensions?.jsonText("role"),
            selective = obj.jsonBool("selective") ?: true,
            selectiveLogic = SelectiveLogic.fromNumeric(obj.jsonInt("selectiveLogic")),
            caseSensitive = extensions?.jsonBool("case_sensitive", "caseSensitive"),
            matchWholeWords = extensions?.jsonBool("match_whole_words", "matchWholeWords"),
            scanDepth = extensions?.jsonInt("scan_depth", "scanDepth"),
            ignoreBudget = extensions?.jsonBool("ignore_budget", "ignoreBudget"),
            extras = extrasOf(obj, ENTRY_KEYS),
            extensionExtras = extensions?.let { extrasOf(it, EXTENSION_KEYS) },
            visibility = mistbell.visibility,
            revealKeys = mistbell.revealKeys,
            revealBy = mistbell.revealBy,
        )
    }

    /** 老卡用 disable 表示禁用，与 enabled 反相；两个都在时以 enabled 为准。 */
    private fun enabledOf(obj: JsonObject): Boolean {
        val enabled = obj.jsonBool("enabled")
        if (enabled != null) return enabled
        return obj.jsonBool("disable") != true
    }

    /**
     * 位置优先级：extensions.position 的数字 > 顶层数字 position（独立文件这么写）> 规范字符串。
     * 都没写就返回 null，导出时也不补。
     */
    private fun positionNumericOf(
        obj: JsonObject,
        extensions: JsonObject?,
    ): Int? {
        val numeric = extensions?.jsonInt("position") ?: obj.jsonInt("position")
        if (numeric != null) return numeric
        return when (obj.jsonText("position")?.trim()?.lowercase()) {
            "before_char" -> WorldBookPosition.BEFORE_CHAR.numeric
            "after_char" -> WorldBookPosition.AFTER_CHAR.numeric
            else -> null
        }
    }

    /**
     * 概率换算：酒馆写 0–100 百分数，个别卡写 0–1 小数。
     * 收敛规则沿用旧仓库在 StInterop 定的：≤1 按小数，>1 按百分数。
     * 代价是 1 本身有歧义（1% 还是 100%），这里按小数读。
     */
    private fun probabilityOf(
        obj: JsonObject,
        extensions: JsonObject?,
    ): Double {
        val raw = extensions?.jsonDouble("probability") ?: obj.jsonDouble("probability") ?: 1.0
        val normalized = if (raw > 1.0) raw / PERCENT else raw
        return normalized.coerceIn(0.0, 1.0)
    }

    private fun extrasOf(
        obj: JsonObject,
        known: Set<String>,
    ): JsonObject? {
        val rest = obj.filterKeys { it !in known }
        return if (rest.isEmpty()) null else JsonObject(rest)
    }
}
