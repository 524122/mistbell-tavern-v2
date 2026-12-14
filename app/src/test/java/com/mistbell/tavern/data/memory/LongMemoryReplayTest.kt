package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.MemorySelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 132 轮长会话的 ORACLE 离线基线。
 *
 * 不调用模型：抽取由夹具直接给出，经过生产同一套 FactLifecycle、BranchFacts、
 * MemorySelector 与 PromptBuilder（含历史窗口），检查探针的最终请求并写报告。
 * 数字是当前管线的基线；修了对应缺陷后要一起更新这里和基线文档。
 */
class LongMemoryReplayTest {
    @Test
    fun longConversationMatchesTheOracleBaseline() {
        val result = LongMemoryRunner.run()
        val summary = LongMemoryReport.write(result)

        assertEquals(LongMemoryFixture.TURNS, summary.turns)
        assertEquals(LongMemoryFixture.TURNS * 2, summary.messageCount)
        assertEquals(LongMemoryFixture.probes.size, summary.probes)
        assertEquals("所有探针都应是有效探针", summary.probes, summary.effectiveProbes)
        assertEquals(10, summary.targetHits)
        assertEquals(10, summary.targetChecks)
        assertEquals(7, summary.indirectHits)
        assertEquals(7, summary.indirectTerms)
        assertEquals(6, summary.indirectFullHits)
        assertEquals(6, summary.indirectProbes)
        assertEquals(3, summary.staleProbes)
        assertEquals(0, summary.staleHitProbes)
        assertEquals(234, summary.memoryLines)
        assertEquals(221, summary.irrelevantLines)
        assertEquals(MemorySelector.budgetOf(LongMemoryFixture.CONTEXT_TOKENS), summary.memoryBudget)
        assertEquals(475, summary.maxMemoryTokens)
        assertTrue(summary.avgTotalTokens <= LongMemoryFixture.CONTEXT_TOKENS)
        assertEquals(LongMemoryFixture.CONTEXT_TOKENS, summary.maxTotalTokens)
        assertEquals(127, summary.minWindow)
        assertEquals(136, summary.maxWindow)
        assertEquals(35, summary.minTruncated)
        assertEquals(123, summary.maxTruncated)
        assertEquals(5, summary.branchChecks)
        assertEquals(0, summary.branchLeaks)
        assertTrue(summary.branchAControl)
        assertEquals(0, summary.lockMisfires)
        assertTrue(summary.lockedConflictKept)
        assertEquals(false, summary.oldWorksActive)
        assertEquals(0, summary.oldLinActive)
        assertEquals(44, summary.plannedFacts)
        assertEquals(37, summary.insertedMain)
        assertEquals(37, summary.storeAtEnd)
        assertEquals(0, summary.failures.size)
    }
}
