package com.mistbell.tavern.data.story

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 选项解析的夹具计数。
 *
 * 数的是解析器对固定回复的成功条数，不是真实模型的解析成功率。
 * 采纳后矛盾率要真实回复和人工标注，这里没有。
 */
class OptionsParseOracleTest {
    @Test
    fun fixtureCountsParsedReplies() {
        val replies = replies()
        val parsed = replies.filter { StoryOptions.parse(it.second).parsed }.map { it.first }
        val attempted = replies.filter { StoryOptions.parse(it.second).attempted }.map { it.first }

        assertEquals(listOf("two", "three", "four"), parsed)
        assertEquals(REPLIES, replies.size)
        assertEquals(PARSED, parsed.size)
        assertEquals(ATTEMPTED, attempted.size)
        assertFalse(attempted.contains("prose"))
    }

    @Test
    fun parsedFixtureKeepsProseWithoutTheFence() {
        val text = replies().first { it.first == "two" }.second
        val parsed = StoryOptions.parse(text)

        assertEquals("店里只有一盏灯。", parsed.prose)
        assertFalse(parsed.prose.contains("mistbell-options"))
    }

    private fun replies(): List<Pair<String, String>> {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/story-options.json"))
        val root = Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
        return root.getValue("replies").jsonArray.map { element ->
            val item = element.jsonObject
            item.getValue("id").jsonPrimitive.content to item.getValue("text").jsonPrimitive.content
        }
    }

    private companion object {
        const val REPLIES = 10
        const val PARSED = 3
        const val ATTEMPTED = 9
    }
}
