package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.PromptSegment
import com.mistbell.tavern.data.prompt.SegmentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 幕后详情：玩家问「它到底看到了什么」，这里要答得出来。
 *
 * 预算、注入溯源、判定明细与原始记忆都要有具体内容，不能只有一句「已发送」。
 */
class BehindDetailsTest {
    @Test
    fun budgetShowsTheUsedTokensAndTheRoom() {
        val lines = BehindDetails.lines(trace(), emptyList(), emptyList(), 8192)

        assertEquals("预算", lines.first().title)
        assertTrue(lines.first().detail.contains("120"))
        assertTrue(lines.first().detail.contains("8192"))
    }

    @Test
    fun segmentsShowTheirSourceAndText() {
        val lines = BehindDetails.lines(trace(), emptyList(), emptyList(), 8192)

        val segment = lines.first { it.title.startsWith("角色设定") }
        assertTrue(segment.title.contains("角色卡：林岚"))
        assertTrue(segment.detail.contains("林岚在雨夜书店"))
        assertTrue(segment.detail.contains("120 token"))
    }

    @Test
    fun aSegmentThatWasDroppedStillSaysSo() {
        val dropped =
            trace().copy(
                segments =
                    listOf(
                        PromptSegment("世界书", "世界书：旧设定", SegmentKind.WORLD_BOOK, "被挤掉的一条", 30, injected = false),
                    ),
            )

        val lines = BehindDetails.lines(dropped, emptyList(), emptyList(), 8192)

        val segment = lines.first { it.title.startsWith("世界书") }
        assertTrue(segment.detail.contains("命中但没注入"))
    }

    @Test
    fun checksSayWhetherTheyWereNarrated() {
        val pending = StoredCheck(2, 12, 8, false, "体力 80 改为 75。", id = 1, pendingPrompt = true, name = "辨认足迹")
        val told = StoredCheck(9, 12, 8, true, "", id = 2, pendingPrompt = false, name = "辨认足迹")

        val lines = BehindDetails.lines(trace(), emptyList(), listOf(pending, told), 8192)

        assertTrue(lines.any { it.detail.contains("还没讲") })
        assertTrue(lines.any { it.detail.contains("已讲过") })
    }

    @Test
    fun rawMemoriesShowTheOriginalTextAndItsStatus() {
        val fact =
            MemoryFact(
                id = 1,
                subject = "林岚",
                relation = "在",
                objectText = "书店",
                type = "FACT",
                status = FactStatus.LOCKED,
                sourceMessageId = 7,
                rawText = "林岚在书店",
                importance = 0.5,
            )

        val lines = BehindDetails.lines(trace(), listOf(fact), emptyList(), 8192)

        assertTrue(lines.any { it.detail.contains("林岚在书店") })
        assertTrue(lines.any { it.title.contains("已锁定") })
    }

    @Test
    fun withoutATraceThereIsNothingToShow() {
        val lines = BehindDetails.lines(null, emptyList(), emptyList(), 8192)

        assertEquals(1, lines.size)
        assertTrue(lines.first().detail.contains("还没有发过消息"))
    }

    private fun trace(): InjectionTrace =
        InjectionTrace(
            listOf(
                PromptSegment("角色设定", "角色卡：林岚", SegmentKind.CHARACTER, "林岚在雨夜书店看店", 120),
            ),
        )
}
