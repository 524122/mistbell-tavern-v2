package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 世界书解析的回归：两种 entries 形状、老字段、位置与概率的收敛规则。
 */
class WorldBookParserTest {
    @Test
    fun readsBookLevelFields() {
        val book = cardBook()

        assertEquals("旧书店设定", book.name)
        assertEquals("林岚的世界书", book.description)
        assertEquals(3, book.scanDepth)
        assertEquals(512, book.tokenBudget)
        assertEquals(false, book.recursiveScanning)
        assertEquals(3, book.entries.size)
    }

    @Test
    fun readsCanonicalEntryFields() {
        val entry = cardBook().entries[0]

        assertEquals(11, entry.uid)
        assertEquals("书店的规矩", entry.comment)
        assertEquals("旧书店只在深夜开门，货架第三排放着不卖的书。", entry.content)
        assertEquals(listOf("书店", "旧书"), entry.keys)
        assertEquals(listOf("规矩", "开门"), entry.secondaryKeys)
        assertTrue(entry.enabled)
        assertFalse(entry.constant)
        assertEquals(100, entry.insertionOrder)
        assertEquals(1, entry.positionNumeric)
        assertEquals(WorldBookPosition.AFTER_CHAR, entry.position)
        assertEquals(0.75, entry.probability, TOLERANCE)
        assertTrue(entry.useProbability)
        assertEquals(4, entry.depth)
        assertEquals("system", entry.role)
        assertTrue(entry.selective)
        assertEquals(SelectiveLogic.AND_ANY, entry.selectiveLogic)
        assertEquals(false, entry.caseSensitive)
        assertEquals(true, entry.matchWholeWords)
        assertEquals(2, entry.scanDepth)
        assertEquals(false, entry.ignoreBudget)
    }

    @Test
    fun readsFractionProbabilityAndStringPosition() {
        val entry = cardBook().entries[1]

        assertEquals(12, entry.uid)
        assertTrue(entry.constant)
        assertEquals(emptyList<String>(), entry.keys)
        assertEquals(0, entry.positionNumeric)
        assertEquals(WorldBookPosition.BEFORE_CHAR, entry.position)
        assertEquals(0.5, entry.probability, TOLERANCE)
        // 没写的字段走酒馆默认值：次键门控默认开、逻辑默认 AND_ANY、概率默认恒触发。
        assertTrue(entry.selective)
        assertEquals(SelectiveLogic.AND_ANY, entry.selectiveLogic)
        assertTrue(entry.useProbability)
        assertNull(entry.depth)
        assertNull(entry.caseSensitive)
    }

    @Test
    fun prefersNumericPositionFromExtensions() {
        val entry = cardBook().entries[2]

        assertEquals(4, entry.positionNumeric)
        assertEquals(WorldBookPosition.AT_DEPTH, entry.position)
        assertEquals(2, entry.depth)
        assertFalse(entry.selective)
        assertEquals(SelectiveLogic.AND_ALL, entry.selectiveLogic)
        // camelCase 的老写法也要认。
        assertEquals(true, entry.caseSensitive)
        assertEquals(false, entry.matchWholeWords)
    }

    @Test
    fun readsLegacyKeysAndDisableFlag() {
        val entry = legacyBook().entries.first { it.uid == 7 }

        assertEquals(listOf("雨"), entry.keys)
        assertEquals(emptyList<String>(), entry.secondaryKeys)
        assertTrue(entry.enabled)
        assertEquals(0, entry.positionNumeric)
        assertEquals(1.0, entry.probability, TOLERANCE)
    }

    @Test
    fun expandsUidMapEntries() {
        val book = legacyBook()

        assertEquals(2, book.entries.size)
        assertEquals(listOf(7, 9), book.entries.map { it.uid })
        val disabled = book.entries.first { it.uid == 9 }
        assertEquals(listOf("灯", "台灯"), disabled.keys)
        assertTrue(disabled.constant)
        assertFalse(disabled.enabled)
        assertNull(disabled.positionNumeric)
        assertEquals(1.0, disabled.probability, TOLERANCE)
    }

    @Test
    fun keepsUnknownFieldsAndDropsConsumedOnes() {
        val book = cardBook()

        assertTrue(book.extras?.containsKey("unknown_book_field") == true)
        val entry = book.entries[0]
        assertTrue(entry.extras?.containsKey("unknown_entry_field") == true)
        assertTrue(entry.extensionExtras?.containsKey("group_weight") == true)
        // 被识别走的键不进 extras，否则导出会写出两套字段名。
        assertFalse(entry.extras?.containsKey("keys") == true)
        assertFalse(entry.extensionExtras?.containsKey("case_sensitive") == true)
    }

    @Test
    fun fallsBackToIndexWhenUidMissing() {
        val book = WorldBookParser.parse("""{"entries":[{"content":"甲"},{"content":"乙"}]}""")

        assertEquals(listOf(0, 1), requireNotNull(book).entries.map { it.uid })
    }

    @Test
    fun returnsNullForNonObjectInput() {
        assertNull(WorldBookParser.parse("[]"))
        assertNull(WorldBookParser.parse("null"))
        assertNull(WorldBookParser.parse("不是 JSON"))
    }

    @Test
    fun returnsEmptyBookWhenEntriesMissing() {
        val book = requireNotNull(WorldBookParser.parse("{}"))

        assertEquals(emptyList<WorldBookEntry>(), book.entries)
        assertNull(book.extras)
    }

    @Test
    fun readsMistbellRevealAndKeepsItOnExport() {
        val raw =
            """
            {
              "entries": [{
                "uid": 1,
                "content": "谜底",
                "keys": ["灯"],
                "extensions": {
                  "position": 1,
                  "mistbell": {
                    "visibility": "hidden",
                    "reveal_keys": ["银铃", "/灯$/"],
                    "reveal_by": "player",
                    "note": "别提前说"
                  }
                }
              }]
            }
            """.trimIndent()
        val book = parsedBook(raw)
        val entry = book.entries.single()

        assertEquals(EntryVisibility.HIDDEN, entry.visibility)
        assertEquals(listOf("银铃", "/灯$/"), entry.revealKeys)
        assertEquals(RevealBy.PLAYER, entry.revealBy)

        val exported = parsedBook(WorldBookJson.bookJson(book)).entries.single()
        assertEquals(EntryVisibility.HIDDEN, exported.visibility)
        assertEquals(listOf("银铃", "/灯$/"), exported.revealKeys)
        assertEquals(RevealBy.PLAYER, exported.revealBy)
        val mistbell = exported.extensionExtras?.get("mistbell") as JsonObject
        assertEquals("别提前说", mistbell.jsonText("note"))
    }

    @Test
    fun unmarkedEntryStaysKnownAndExportsWithoutMistbell() {
        val raw = """{"entries":[{"uid":1,"content":"规矩","keys":["书店"]}]}"""
        val entry = requireNotNull(WorldBookParser.parse(raw)).entries.single()

        assertEquals(EntryVisibility.KNOWN, entry.visibility)
        assertTrue(entry.revealKeys.isEmpty())
        assertEquals(RevealBy.ANY, entry.revealBy)
        assertFalse(WorldBookJson.bookJson(requireNotNull(WorldBookParser.parse(raw))).contains("mistbell"))
    }

    @Test
    fun unknownVisibilityStaysKnown() {
        val raw =
            """
            {
              "entries": [{
                "uid": 1,
                "content": "x",
                "extensions": {"mistbell": {"visibility": "secret", "reveal_by": "crowd"}}
              }]
            }
            """.trimIndent()
        val entry = requireNotNull(WorldBookParser.parse(raw)).entries.single()

        assertEquals(EntryVisibility.KNOWN, entry.visibility)
        assertEquals(RevealBy.ANY, entry.revealBy)
    }

    @Test
    fun readsProbabilityOfOneAsFraction() {
        val raw = """{"entries":[{"uid":1,"content":"x","extensions":{"probability":1}}]}"""

        val book = requireNotNull(WorldBookParser.parse(raw))

        assertEquals(1.0, book.entries[0].probability, TOLERANCE)
    }

    private fun parsedBook(raw: String): WorldBook = requireNotNull(WorldBookParser.parse(raw))

    private fun cardBook(): WorldBook = parseFixture("character-book-v2.json")

    private fun legacyBook(): WorldBook = parseFixture("world-book-legacy.json")

    private fun parseFixture(name: String): WorldBook {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/" + name))
        return requireNotNull(WorldBookParser.parse(stream.bufferedReader().use { it.readText() }))
    }

    private companion object {
        const val TOLERANCE = 0.0001
    }
}
