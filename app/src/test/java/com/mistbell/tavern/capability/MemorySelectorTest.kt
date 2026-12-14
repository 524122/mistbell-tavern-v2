package com.mistbell.tavern.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 关键词最多 3 条，改口的排前面。预算夹在 120 到 1200。最近 40 楼不进原句。 */
class MemorySelectorTest {
    @Test
    fun disabledMemoryInjectsNothing() {
        val blocks =
            MemorySelector.blocks(
                MemoryPrompt(enabled = false, facts = listOf(fact(1, "书店", "书店"))),
                "书店",
                LARGE_CONTEXT,
            )

        assertNull(blocks.facts)
        assertNull(blocks.recall)
    }

    @Test
    fun keywordHitsPreferTheUpdatedLineAndStopAtThree() {
        val facts =
            listOf(
                fact(1, "甲物", "普通甲"),
                fact(2, "乙物", "已改为乙"),
                fact(3, "丙物", "普通丙"),
                fact(4, "丁物", "普通丁"),
            )
        val blocks =
            MemorySelector.blocks(
                MemoryPrompt(enabled = true, facts = facts),
                "甲物乙物丙物丁物",
                LARGE_CONTEXT,
            )
        val text = blocks.facts.orEmpty()

        assertTrue(text.contains("已改为乙"))
        assertTrue(text.contains("普通丁"))
        assertTrue(text.indexOf("已改为乙") < text.indexOf("普通甲"))
        assertTrue(text.indexOf("普通甲") < text.indexOf("普通丙"))
        assertTrue(text.indexOf("普通丙") < text.indexOf("普通丁"))
    }

    @Test
    fun budgetClamps() {
        assertEquals(MemorySelector.BUDGET_MIN, MemorySelector.budgetOf(SMALL_CONTEXT))
        assertEquals(MemorySelector.BUDGET_MAX, MemorySelector.budgetOf(HUGE_CONTEXT))
        assertEquals(ORACLE_BUDGET, MemorySelector.budgetOf(ORACLE_CONTEXT))
    }

    @Test
    fun recallSkipsRecentLinesAndSupersededSources() {
        val recent = RecallCandidate(1, "书店规矩还在", RECENT)
        val old = RecallCandidate(2, "书店规矩写在门口", OLD)
        val excluded = RecallCandidate(3, "书店规矩被划掉", OLD)
        val blocks =
            MemorySelector.blocks(
                MemoryPrompt(
                    enabled = true,
                    recall = listOf(recent, old, excluded),
                    excludedMessageIds = setOf(excluded.messageId),
                ),
                "书店规矩",
                LARGE_CONTEXT,
            )

        assertEquals("## 早先原句\n书店规矩写在门口", blocks.recall)
    }

    private fun fact(
        id: Long,
        objectText: String,
        raw: String,
    ): KnownFact = KnownFact(id, "likes", "角色", objectText, raw)

    private companion object {
        const val SMALL_CONTEXT = 100
        const val HUGE_CONTEXT = 10000
        const val ORACLE_CONTEXT = 480
        const val ORACLE_BUDGET = 120
        const val LARGE_CONTEXT = 8000
        const val RECENT = 39
        const val OLD = 40
    }
}
