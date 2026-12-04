package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 世界书导出的回归：字段名必须是酒馆认的那一套，未知字段不能丢。
 */
class WorldBookJsonTest {
    @Test
    fun writesCanonicalFieldNames() {
        val entry = entryJson(0)

        assertEquals(
            setOf(
                "uid", "comment", "content", "keys", "secondary_keys", "enabled", "constant",
                "insertion_order", "position", "selective", "selectiveLogic", "useProbability",
                "unknown_entry_field", "extensions",
            ),
            entry.keys,
        )
    }

    @Test
    fun writesPositionAsSpecStringAndNumericExtension() {
        val first = entryJson(0)
        val second = entryJson(1)
        val third = entryJson(2)

        assertEquals(JsonPrimitive("after_char"), first["position"])
        assertEquals(JsonPrimitive(1), extensionsOf(first)["position"])
        assertEquals(JsonPrimitive("before_char"), second["position"])
        assertEquals(JsonPrimitive(0), extensionsOf(second)["position"])
        // 真实位置是 @D：规范字符串只能写 after_char，数字留在 extensions 里。
        assertEquals(JsonPrimitive("after_char"), third["position"])
        assertEquals(JsonPrimitive(4), extensionsOf(third)["position"])
    }

    @Test
    fun writesProbabilityAsPercent() {
        assertEquals(JsonPrimitive(75), extensionsOf(entryJson(0))["probability"])
        assertEquals(JsonPrimitive(50), extensionsOf(entryJson(1))["probability"])
        assertEquals(JsonPrimitive(100), extensionsOf(entryJson(2))["probability"])
    }

    @Test
    fun writesEntriesAsArray() {
        val root = WorldBookJson.book(cardBook())

        assertTrue(root["entries"] is JsonArray)
        assertEquals(3, (root["entries"] as JsonArray).size)
    }

    @Test
    fun keepsUnknownFields() {
        val root = WorldBookJson.book(cardBook())
        val entry = entryJson(0)

        assertTrue(root.containsKey("unknown_book_field"))
        assertTrue(entry.containsKey("unknown_entry_field"))
        assertEquals(JsonPrimitive(100), extensionsOf(entry)["group_weight"])
    }

    @Test
    fun omitsPositionWhenAbsent() {
        val root = WorldBookJson.book(legacyBook())
        val entry = (root["entries"] as JsonArray)[1] as JsonObject

        assertFalse(entry.containsKey("position"))
        assertFalse(extensionsOf(entry).containsKey("position"))
        // 老卡的 disable 已经翻成 enabled，不再写回去。
        assertEquals(JsonPrimitive(false), entry["enabled"])
        assertFalse(entry.containsKey("disable"))
    }

    @Test
    fun roundTripsThroughExport() {
        val original = cardBook()

        val restored = requireNotNull(WorldBookParser.parse(WorldBookJson.bookJson(original)))

        assertEquals(original, restored)
    }

    private fun cardBook(): WorldBook = parseFixture("character-book-v2.json")

    private fun legacyBook(): WorldBook = parseFixture("world-book-legacy.json")

    private fun entryJson(index: Int): JsonObject {
        val root = WorldBookJson.book(cardBook())
        return (root["entries"] as JsonArray)[index] as JsonObject
    }

    private fun extensionsOf(entry: JsonObject): JsonObject = entry["extensions"] as JsonObject

    private fun parseFixture(name: String): WorldBook {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/" + name))
        return requireNotNull(WorldBookParser.parse(stream.bufferedReader().use { it.readText() }))
    }
}
