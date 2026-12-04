package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 角色卡 JSON 的生成。
 *
 * 三种产物：
 * - canonical：应用内部存库的形状，字段摊平在根上；
 * - buildV2：`chara` chunk 用的 CCv2；
 * - buildV3：`ccv3` chunk 用的 CCv3（导出主格式）。
 *
 * 未知字段（extras）在三种产物里都原样带出去。
 */
object CardJson {
    fun canonical(card: CharacterCard): String = dataObject(card).toString()

    fun buildV2(card: CharacterCard): String =
        buildJsonObject {
            put("spec", JsonPrimitive(CharacterCard.SPEC_V2))
            put("spec_version", JsonPrimitive(CharacterCard.SPEC_VERSION_V2))
            put("data", dataObject(card))
        }.toString()

    fun buildV3(card: CharacterCard): String =
        buildJsonObject {
            put("spec", JsonPrimitive(CharacterCard.SPEC_V3))
            put("spec_version", JsonPrimitive(CharacterCard.SPEC_VERSION_V3))
            put("data", dataObject(card))
        }.toString()

    private fun dataObject(card: CharacterCard): JsonObject =
        buildJsonObject {
            put("name", JsonPrimitive(card.name))
            put("description", JsonPrimitive(card.description))
            put("personality", JsonPrimitive(card.personality))
            put("scenario", JsonPrimitive(card.scenario))
            put("first_mes", JsonPrimitive(card.firstMessage))
            put("mes_example", JsonPrimitive(card.exampleMessage))
            put("system_prompt", JsonPrimitive(card.systemPrompt))
            put("post_history_instructions", JsonPrimitive(card.postHistoryInstructions))
            put("alternate_greetings", JsonArray(card.alternateGreetings.map { JsonPrimitive(it) }))
            put("creator", JsonPrimitive(card.creator))
            put("character_version", JsonPrimitive(card.characterVersion))
            put("tags", JsonArray(card.tags.map { JsonPrimitive(it) }))
            card.extensions?.let { put("extensions", it) }
            card.characterBook?.let { put("character_book", it) }
            card.extras?.forEach { (key, value) -> put(key, value) }
        }
}
