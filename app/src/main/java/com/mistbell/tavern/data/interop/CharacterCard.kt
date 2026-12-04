package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonObject

/**
 * 一张角色卡。
 *
 * 字段名沿用 SillyTavern 的 CCv2/CCv3 命名，导出时不用做键名转换。
 * extras 装解析时没被识别走的键：卡格式会随版本长出新字段，
 * 原样留着才能在导出时透传回去（旧仓库在这上面丢过字段）。
 */
data class CharacterCard(
    val spec: String = SPEC_V2,
    val specVersion: String = SPEC_VERSION_V2,
    val name: String = "",
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    val firstMessage: String = "",
    val exampleMessage: String = "",
    val systemPrompt: String = "",
    val postHistoryInstructions: String = "",
    val alternateGreetings: List<String> = emptyList(),
    val creator: String = "",
    val characterVersion: String = "",
    val tags: List<String> = emptyList(),
    val extensions: JsonObject? = null,
    val characterBook: JsonObject? = null,
    val extras: JsonObject? = null,
) {
    companion object {
        const val SPEC_V2 = "chara_card_v2"
        const val SPEC_VERSION_V2 = "2.0"
        const val SPEC_V3 = "chara_card_v3"
        const val SPEC_VERSION_V3 = "3.0"
    }
}
