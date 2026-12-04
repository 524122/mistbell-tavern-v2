// 读 JSON 的小工具：按候选键名依次取第一个能用的值。
//
// 单独放一个文件而不是塞进各个解析器：世界书有一堆"同一语义、多种写法"的字段
// （老键名、snake_case 与 camelCase 并存），每个解析器各写一份只会让容错规则走样。
//
// 写成文件头注释而不是 KDoc：文件里全是顶层函数，没有声明可以挂 KDoc，
// 悬空的 KDoc 紧挨着函数 KDoc 会被 ktlint 的 no-consecutive-comments 判违规。

package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 取第一个不是 JSON null 的值，数字与布尔也按字面文本取。 */
internal fun JsonObject.jsonText(vararg names: String): String? =
    names.firstNotNullOfOrNull { name -> (this[name] as? JsonPrimitive)?.contentOrNull }

/** 布尔容错：老数据里 true/false 与 1/0 都见过。 */
internal fun JsonObject.jsonBool(vararg names: String): Boolean? {
    return when (jsonText(*names)?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

internal fun JsonObject.jsonInt(vararg names: String): Int? = jsonText(*names)?.trim()?.toIntOrNull()

internal fun JsonObject.jsonDouble(vararg names: String): Double? = jsonText(*names)?.trim()?.toDoubleOrNull()

/**
 * 取字符串数组：数组原样读，单个字符串规整成单元素（老卡这么写）。
 *
 * 空串与空元素直接丢掉：空键在匹配阶段只会误触发，留着还得再防一次。
 * 逗号分隔的老写法这里不切分——酒馆是否按逗号切尚未核实，切错了会把正则键拆坏。
 */
internal fun JsonObject.jsonStringList(vararg names: String): List<String> {
    val found = names.firstNotNullOfOrNull { name -> stringListAt(this[name]) }
    return found ?: emptyList()
}

private fun stringListAt(value: JsonElement?): List<String>? {
    return when (value) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }
        is JsonPrimitive -> listOfNotNull(value.contentOrNull).filter { it.isNotBlank() }
        else -> null
    }
}
