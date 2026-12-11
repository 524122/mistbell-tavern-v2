package com.mistbell.tavern.data.story

import com.mistbell.tavern.capability.AssemblyInput
import com.mistbell.tavern.capability.HistoryContributor
import com.mistbell.tavern.capability.HistoryLine
import com.mistbell.tavern.capability.PromptTuning
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.prompt.MacroContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryOptionsTest {
    @Test
    fun replyWithoutABlockStaysProse() {
        val parsed = StoryOptions.parse("店里只有一盏灯。")

        assertEquals("店里只有一盏灯。", parsed.prose)
        assertFalse(parsed.attempted)
        assertTrue(parsed.choices.isEmpty())
    }

    @Test
    fun trailingBlockBecomesChoicesAndLeavesTheProse() {
        val parsed = StoryOptions.parse(PROSE + "\n" + block(listOf("去柜台问价", "先离开")))

        assertEquals(PROSE, parsed.prose)
        assertEquals(listOf("去柜台问价", "先离开"), parsed.choices)
        assertTrue(parsed.parsed)
    }

    @Test
    fun brokenBlockKeepsTheWholeReply() {
        val reply = PROSE + "\n" + StoryOptions.OPEN + "\n- 只有一条\n```"
        val parsed = StoryOptions.parse(reply)

        assertEquals(reply, parsed.prose)
        assertTrue(parsed.attempted)
        assertFalse(parsed.parsed)
        assertTrue(parsed.choices.isEmpty())
    }

    @Test
    fun markerMentionedInsideTheProseIsNotABlock() {
        val reply = "他提醒我别写 " + StoryOptions.OPEN + " 这种标记。"
        val parsed = StoryOptions.parse(reply)

        assertEquals(reply, parsed.prose)
        assertFalse(parsed.attempted)
        assertTrue(parsed.choices.isEmpty())
    }

    @Test
    fun markerWithTextAfterItOnTheSameLineIsNotABlock() {
        val reply = PROSE + "\n" + StoryOptions.OPEN + " 是标记示例\n正文还在继续。"
        val parsed = StoryOptions.parse(reply)

        assertEquals(reply, parsed.prose)
        assertFalse(parsed.attempted)
        assertEquals(reply, StoryOptions.preview(reply))
    }

    @Test
    fun aMarkerFollowedByAnOptionOnTheSameLineStillCountsAsAnAttempt() {
        val reply = PROSE + "\n" + StoryOptions.OPEN + " - 去柜台问价\n- 先离开\n```"
        val parsed = StoryOptions.parse(reply)

        assertEquals(reply, parsed.prose)
        assertTrue(parsed.attempted)
        assertFalse(parsed.parsed)
    }

    @Test
    fun aCrlfBlockStillCounts() {
        val reply = PROSE + "\r\n" + StoryOptions.OPEN + "\r\n- 去柜台问价\r\n- 先离开\r\n```"
        val parsed = StoryOptions.parse(reply)

        assertTrue(parsed.parsed)
        assertEquals(listOf("去柜台问价", "先离开"), parsed.choices)
        assertEquals(PROSE, parsed.prose)
    }

    @Test
    fun textAfterTheBlockStaysInTheProse() {
        val reply = PROSE + "\n" + block(listOf("去柜台问价", "先离开")) + "\n还有一句"
        val parsed = StoryOptions.parse(reply)

        assertEquals(reply, parsed.prose)
        assertTrue(parsed.attempted)
        assertFalse(parsed.parsed)
    }

    @Test
    fun streamingPreviewHidesTheHalfWrittenBlock() {
        val half = PROSE + "\n" + StoryOptions.OPEN + "\n- 去柜台问价"

        assertEquals(PROSE, StoryOptions.preview(half))
        assertEquals(PROSE, StoryOptions.preview(PROSE))
    }

    @Test
    fun historySentToTheModelOmitsTheBlock() {
        val reply = PROSE + "\n" + block(listOf("去柜台问价", "先离开"))
        val input =
            AssemblyInput(
                card = CharacterCard(),
                history = listOf(HistoryLine(1L, "assistant", reply)),
                userInput = "",
                macros = MacroContext(charName = "", userName = ""),
                worldBook = null,
                tuning = PromptTuning(CONTEXT),
            )
        val text = HistoryContributor.contribute(input).single().piece.text

        assertEquals(PROSE, text)
    }

    @Test
    fun failedParseIsRecordedAsDropped() {
        val ledger = StoryOptions.ledger(StoryOptions.parse(PROSE + "\n" + StoryOptions.OPEN + "\n- 只有一条\n```"))

        assertEquals(Phase.OPTIONS, ledger.phase)
        assertEquals(Ledgers.DROPPED, ledger.entries.single().body.decision)
    }

    @Test
    fun parseRateCountsRepliesThatYieldChoices() {
        val replies =
            listOf(
                PROSE,
                PROSE + "\n" + block(listOf("去柜台问价", "先离开")),
                PROSE + "\n" + block(listOf("留下", "出门", "上楼")),
                PROSE + "\n" + StoryOptions.OPEN + "\n- 只有一条\n```",
            )
        val parsed = replies.count { StoryOptions.parse(it).parsed }

        assertEquals(2, parsed)
        assertEquals(4, replies.size)
    }

    private fun block(choices: List<String>): String {
        return StoryOptions.OPEN + "\n" + choices.joinToString("\n") { "- " + it } + "\n```"
    }

    private companion object {
        const val PROSE = "店里只有一盏灯。"
        const val CONTEXT = 1024
    }
}
