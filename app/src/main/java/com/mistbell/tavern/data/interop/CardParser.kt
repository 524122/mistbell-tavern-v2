package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 角色卡解析：容错地读 CCv2 / CCv3 / TavernAI v1 三种形状。
 *
 * 形状差异（都见过真实卡）：
 * - CCv2/CCv3：字段在根上，或包在 `data` 里；
 * - TavernAI v1：老键名（char_name、world_scenario、char_greeting……）。
 *
 * 解析失败一律返回 null，交给调用方决定是提示还是跳过，不抛异常打断导入流程。
 */
object CardParser {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    private val KNOWN_KEYS =
        setOf(
            "spec", "spec_version", "name", "description", "personality", "scenario",
            "first_mes", "mes_example", "system_prompt", "post_history_instructions",
            "alternate_greetings", "creator", "character_version", "tags", "extensions",
            "character_book", "data",
            "char_name", "char_description", "char_persona", "world_scenario", "char_greeting",
        )

    fun parse(raw: String): CharacterCard? {
        val root = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        return parse(root)
    }

    fun parse(root: JsonObject): CharacterCard {
        val data = root["data"] as? JsonObject ?: root
        return CharacterCard(
            spec = specOf(root, data),
            specVersion = specVersionOf(root, data),
            name = data.text("name", "char_name"),
            description = data.text("description", "char_description"),
            personality = data.text("personality", "char_persona"),
            scenario = data.text("scenario", "world_scenario"),
            firstMessage = data.text("first_mes", "char_greeting"),
            exampleMessage = data.text("mes_example"),
            systemPrompt = data.text("system_prompt"),
            postHistoryInstructions = data.text("post_history_instructions"),
            alternateGreetings = data.stringList("alternate_greetings"),
            creator = data.text("creator"),
            characterVersion = data.text("character_version"),
            tags = data.stringList("tags"),
            extensions = data["extensions"] as? JsonObject,
            characterBook = data["character_book"] as? JsonObject,
            extras = extras(root, data),
        )
    }

    private fun specOf(
        root: JsonObject,
        data: JsonObject,
    ): String =
        listOf(data.textOrNull("spec"), root.textOrNull("spec"))
            .firstOrNull { !it.isNullOrBlank() }
            ?: CharacterCard.SPEC_V2

    private fun specVersionOf(
        root: JsonObject,
        data: JsonObject,
    ): String =
        listOf(data.textOrNull("spec_version"), root.textOrNull("spec_version"))
            .firstOrNull { !it.isNullOrBlank() }
            ?: CharacterCard.SPEC_VERSION_V2

    private fun extras(
        root: JsonObject,
        data: JsonObject,
    ): JsonObject {
        val merged = LinkedHashMap<String, JsonElement>()
        root.filterKeys { it != "data" && it !in KNOWN_KEYS }.forEach { (key, value) -> merged[key] = value }
        data.filterKeys { it !in KNOWN_KEYS }.forEach { (key, value) -> merged[key] = value }
        return JsonObject(merged)
    }

    private fun JsonObject.textOrNull(vararg names: String): String? =
        names.firstNotNullOfOrNull { name -> (this[name] as? JsonPrimitive)?.contentOrNull }

    private fun JsonObject.text(vararg names: String): String = textOrNull(*names) ?: ""

    private fun JsonObject.stringList(name: String): List<String> =
        (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
}
