package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.story.StoryOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 选项块没解析出来时的显示。
 *
 * 原文要留着（解析失败不丢字），但标记给玩家看没有意义：换成一句说明。
 */
class OptionsDisplayTest {
    @Test
    fun aBrokenBlockShowsANoteInsteadOfTheMarker() {
        val raw = "你推开门。\n" + StoryOptions.OPEN + "\n- 只有一条\n" + FENCE
        val parsed = StoryOptions.parse(raw)

        val shown = optionsDisplay(parsed.prose, parsed)

        assertFalse(shown.contains(StoryOptions.OPEN))
        assertTrue(shown.contains("没解析出来"))
        assertTrue(shown.contains("你推开门。"))
    }

    @Test
    fun aParsedBlockKeepsTheProseOnly() {
        val raw = "你推开门。\n" + StoryOptions.OPEN + "\n- 进去\n- 离开\n" + FENCE
        val parsed = StoryOptions.parse(raw)

        assertEquals("你推开门。", optionsDisplay(parsed.prose, parsed))
    }

    @Test
    fun aNormalReplyIsUntouched() {
        val raw = "你推开门。"
        val parsed = StoryOptions.parse(raw)

        assertEquals(raw, optionsDisplay(parsed.prose, parsed))
    }

    private companion object {
        const val FENCE = "```"
    }
}
