package com.mistbell.tavern.data.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 畸形的输出不能改旧记忆：非字符串的字段不算事实。 */
class ExtractParserTest {
    @Test
    fun nonStringFieldsAreNotFacts() {
        val raw =
            """{"facts":[
                {"subject":"我","relation":"owns","object":null},
                {"subject":7,"relation":"owns","object":"铁剑"},
                {"subject":"我","relation":"owns","object":true},
                {"subject":"我","relation":"owns","object":{"name":"铁剑"}}
            ]}"""

        assertTrue(ExtractParser.facts(raw, 1L).isEmpty())
    }

    @Test
    fun stringFieldsBecomeFacts() {
        val raw =
            """{"facts":[{"subject":"我","relation":"owns","object":"铁剑","raw":"我有一把铁剑","importance":0.8}]}"""
        val fact = ExtractParser.facts(raw, 9L).single()

        assertEquals("我", fact.subject)
        assertEquals("owns", fact.relation)
        assertEquals("铁剑", fact.objectText)
        assertEquals(9L, fact.sourceMessageId)
        assertEquals(0.8, fact.importance, TOLERANCE)
    }

    @Test
    fun blankRelationFallsBackToOther() {
        val raw = """{"facts":[{"subject":"我","relation":"","object":"铁剑"}]}"""

        assertEquals("other", ExtractParser.facts(raw, null).single().relation)
    }

    @Test
    fun brokenOutputYieldsNothing() {
        assertTrue(ExtractParser.facts("这不是 JSON", null).isEmpty())
        assertTrue(ExtractParser.facts("{\"facts\":{}}", null).isEmpty())
    }

    @Test
    fun linksKeepOnlyNumericPairs() {
        val raw = """{"links":[{"new":0,"replaces":1},{"new":"甲","replaces":2},{"new":1}]}"""

        assertEquals(listOf(0 to 1), ExtractParser.links(raw))
    }

    private companion object {
        const val TOLERANCE = 0.0001
    }
}
