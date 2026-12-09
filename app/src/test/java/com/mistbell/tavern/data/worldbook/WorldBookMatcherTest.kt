package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.data.interop.SelectiveLogic
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.prompt.TokenEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 世界书触发的回归：主键、次键四种门控、大小写与全字、正则键、概率、扫描深度、constant。
 */
class WorldBookMatcherTest {
    @Test
    fun matchesPrimaryKeyAndRecordsIt() {
        val book = book(entry(1, "书店", "旧书"))

        val matches = WorldBookMatcher.match(book, scan("今天去书店翻旧书"))

        assertEquals(listOf(1), matches.map { it.entry.uid })
        assertEquals(listOf("书店", "旧书"), matches[0].matchedKeys)
        assertFalse(matches[0].constant)
        assertEquals(TokenEstimator.estimate(matches[0].entry.content), matches[0].tokens)
    }

    @Test
    fun neverTriggersWithoutKeys() {
        val book = book(entry(1))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("随便说点什么")).map { it.entry.uid })
    }

    @Test
    fun constantEntryTriggersWithoutKeys() {
        val book = book(entry(1).copy(constant = true))

        val matches = WorldBookMatcher.match(book, scan(""))

        assertEquals(listOf(1), matches.map { it.entry.uid })
        assertTrue(matches[0].constant)
        assertEquals(emptyList<String>(), matches[0].matchedKeys)
    }

    @Test
    fun skipsDisabledAndBlankEntries() {
        val book = book(entry(1, "书店").copy(enabled = false), entry(2, "书店").copy(content = "  "))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("今天去书店")).map { it.entry.uid })
    }

    @Test
    fun caseSensitivityFollowsEntrySwitch() {
        val insensitive = book(entry(1, "AI"))
        val sensitive = book(entry(1, "AI").copy(caseSensitive = true))

        assertEquals(listOf(1), WorldBookMatcher.match(insensitive, scan("这个 ai 助手")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(sensitive, scan("这个 ai 助手")).map { it.entry.uid })
        assertEquals(listOf(1), WorldBookMatcher.match(sensitive, scan("这个 AI 助手")).map { it.entry.uid })
    }

    @Test
    fun wholeWordBlocksPartialWord() {
        val book = book(entry(1, "cat").copy(matchWholeWords = true))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("a catalog of books")).map { it.entry.uid })
        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("the cat sat")).map { it.entry.uid })
    }

    @Test
    fun phraseKeyIgnoresWholeWordSwitch() {
        val book = book(entry(1, "old book").copy(matchWholeWords = true))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("an old bookstore")).map { it.entry.uid })
    }

    @Test
    fun andAnyNeedsAtLeastOneSecondaryKey() {
        val book = book(gated(SelectiveLogic.AND_ANY))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了，带着伞")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("下雨了")).map { it.entry.uid })
    }

    @Test
    fun notAllFailsOnlyWhenEverySecondaryKeyHits() {
        val book = book(gated(SelectiveLogic.NOT_ALL))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了，带着伞")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("下雨了，带着伞和雨衣")).map { it.entry.uid })
    }

    @Test
    fun notAnyFailsWhenAnySecondaryKeyHits() {
        val book = book(gated(SelectiveLogic.NOT_ANY))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("下雨了，带着伞")).map { it.entry.uid })
    }

    @Test
    fun andAllNeedsEverySecondaryKey() {
        val book = book(gated(SelectiveLogic.AND_ALL))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了，带着伞和雨衣")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("下雨了，带着伞")).map { it.entry.uid })
    }

    @Test
    fun selectiveOffIgnoresSecondaryKeys() {
        val book = book(entry(1, "雨").copy(secondaryKeys = listOf("伞"), selective = false))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了")).map { it.entry.uid })
    }

    @Test
    fun emptySecondaryKeysDoNotGate() {
        val book = book(entry(1, "雨").copy(selective = true, selectiveLogic = SelectiveLogic.AND_ALL))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了")).map { it.entry.uid })
    }

    @Test
    fun defaultScanDepthLooksAtTwoMessages() {
        val book = book(entry(1, "书店"))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("去书店", "去咖啡馆", "去车站")).map { it.entry.uid })
        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("去车站", "去书店")).map { it.entry.uid })
    }

    @Test
    fun entryAndBookScanDepthOverrideDefault() {
        val messages = scan("去书店", "去咖啡馆", "去车站")
        val byEntry = book(entry(1, "书店").copy(scanDepth = 3))
        val byBook = WorldBook(entries = listOf(entry(1, "书店")), scanDepth = 3)
        val entryWins = WorldBook(entries = listOf(entry(1, "书店").copy(scanDepth = 1)), scanDepth = 3)

        assertEquals(listOf(1), WorldBookMatcher.match(byEntry, messages).map { it.entry.uid })
        assertEquals(listOf(1), WorldBookMatcher.match(byBook, messages).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(entryWins, messages).map { it.entry.uid })
    }

    @Test
    fun zeroScanDepthSkipsKeywordScanning() {
        val book = book(entry(1, "书店").copy(scanDepth = 0))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(book, scan("去书店")).map { it.entry.uid })
    }

    @Test
    fun includeNamesLetsSpeakerNamesMatch() {
        val book = book(entry(1, "林岚"))
        val withNames = WorldBookScan(listOf(ScanMessage(name = "林岚", text = "你好")))

        assertEquals(listOf(1), WorldBookMatcher.match(book, withNames).map { it.entry.uid })
        assertEquals(
            emptyList<Int>(),
            WorldBookMatcher.match(book, withNames.copy(includeNames = false)).map { it.entry.uid },
        )
    }

    @Test
    fun probabilityRollDecidesActivation() {
        val roll = FixedRandom(0.5)
        val always = book(entry(1, "雨").copy(probability = 1.0))
        val likely = book(entry(1, "雨").copy(probability = 0.6))
        val unlikely = book(entry(1, "雨").copy(probability = 0.4))
        val never = book(entry(1, "雨").copy(probability = 0.0))

        assertEquals(listOf(1), WorldBookMatcher.match(always, scan("下雨了"), FixedRandom(0.999)).map { it.entry.uid })
        assertEquals(listOf(1), WorldBookMatcher.match(likely, scan("下雨了"), roll).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(unlikely, scan("下雨了"), roll).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(never, scan("下雨了"), roll).map { it.entry.uid })
    }

    @Test
    fun useProbabilityOffAlwaysTriggers() {
        val book = book(entry(1, "雨").copy(probability = 0.0, useProbability = false))

        assertEquals(listOf(1), WorldBookMatcher.match(book, scan("下雨了"), FixedRandom(0.99)).map { it.entry.uid })
    }

    @Test
    fun regexKeyAnchorsAndFlagsOverrideSwitches() {
        val anchored = book(entry(1, "/^雨/"))
        val flagged = book(entry(1, "/rain/i").copy(caseSensitive = true, matchWholeWords = true))

        assertEquals(listOf(1), WorldBookMatcher.match(anchored, scan("雨停了")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(anchored, scan("下雨了")).map { it.entry.uid })
        // 全字开关对正则键不生效：RAIN 后面跟着 S 仍算命中。
        assertEquals(listOf(1), WorldBookMatcher.match(flagged, scan("the RAINS")).map { it.entry.uid })
    }

    @Test
    fun unknownFlagOrBrokenPatternFallsBackToLiteral() {
        val unknownFlag = book(entry(1, "/^雨/u"))
        val broken = book(entry(1, "/[/"))
        val noClosingSlash = book(entry(1, "/^雨"))

        assertEquals(emptyList<Int>(), WorldBookMatcher.match(unknownFlag, scan("雨停了")).map { it.entry.uid })
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(broken, scan("雨停了")).map { it.entry.uid })
        // 缺右斜杠的写法不是 /pattern/flags，按字面量处理。
        assertEquals(emptyList<Int>(), WorldBookMatcher.match(noClosingSlash, scan("雨停了")).map { it.entry.uid })
    }

    @Test
    fun cardBookFixtureTriggersOnKeywords() {
        val book = cardBook()
        val roll = FixedRandom(0.0)

        val rainy = WorldBookMatcher.match(book, scan("今天下雨了"), roll)
        val bookshop = WorldBookMatcher.match(book, scan("去书店看看规矩"), roll)

        assertEquals(listOf(12, 13), rainy.map { it.entry.uid })
        assertEquals(listOf("雨"), rainy.first { it.entry.uid == 13 }.matchedKeys)
        assertEquals(listOf(11, 12), bookshop.map { it.entry.uid })
    }

    private fun gated(logic: SelectiveLogic): WorldBookEntry {
        return entry(1, "雨").copy(secondaryKeys = listOf("伞", "雨衣"), selective = true, selectiveLogic = logic)
    }

    private fun entry(
        uid: Int,
        vararg keys: String,
    ): WorldBookEntry {
        return WorldBookEntry(uid = uid, content = "条目" + uid, keys = keys.toList())
    }

    private fun book(vararg entries: WorldBookEntry): WorldBook = WorldBook(entries = entries.toList())

    private fun scan(vararg texts: String): WorldBookScan {
        return WorldBookScan(messages = texts.map { ScanMessage(text = it) })
    }

    private fun cardBook(): WorldBook {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/character-book-v2.json"))
        return requireNotNull(WorldBookParser.parse(stream.bufferedReader().use { it.readText() }))
    }

    /** 固定掷骰结果：概率语义要能回归，不能靠真随机。 */
    private class FixedRandom(private val value: Double) : Random() {
        override fun nextBits(bitCount: Int): Int = 0

        override fun nextDouble(): Double = value
    }
}
