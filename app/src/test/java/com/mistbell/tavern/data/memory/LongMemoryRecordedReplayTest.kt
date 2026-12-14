package com.mistbell.tavern.data.memory

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 录制回放：先比 EXTRACT/LINK 的 promptDigest，再走生产生命周期、选择器与最终请求。
 * 仓库里的长会话真实录制存在时自动校验；没有时跳过真实录制那一支。
 */
class LongMemoryRecordedReplayTest {
    @Test
    fun frozenLongLogReplaysAndMatchesStoredMetrics() {
        val stream = javaClass.classLoader?.getResourceAsStream("fixtures/long-memory-log.json")
        assumeTrue("还没有 132 轮长会话的真实录制", stream != null)
        val log =
            requireNotNull(stream).bufferedReader(Charsets.UTF_8).use { reader ->
                LongMemoryLogs.decode(reader.readText())
            }
        val summary = LongMemoryReport.writeRecorded(LongMemoryRecordedRun.replay(log), log.model)

        assertEquals(LongMemoryFixture.TURNS, log.turns)
        assertEquals(LongMemoryFixture.TURNS / LongMemoryFixture.INTERVAL, log.batches.size)
        assertEquals(log.targetHits, summary.targetHits)
        assertEquals(log.targetChecks, summary.targetChecks)
        assertEquals(log.indirectHits, summary.indirectHits)
        assertEquals(log.indirectTerms, summary.indirectTerms)
        assertEquals(log.staleHitProbes, summary.staleHitProbes)
        assertEquals(log.staleProbes, summary.staleProbes)
    }

    @Test
    fun syntheticRecordingReplaysThroughTheSamePipeline() =
        runBlocking {
            val log = LongMemoryLiveRun.record("synthetic-oracle") { system, user -> reply(system, user) }
            val decoded = LongMemoryLogs.decode(LongMemoryLogs.encode(log))
            val recorded = LongMemoryReport.summarize(LongMemoryRecordedRun.replay(decoded))
            val oracle = LongMemoryReport.summarize(LongMemoryRunner.run())

            assertEquals(oracle.targetHits, recorded.targetHits)
            assertEquals(oracle.targetChecks, recorded.targetChecks)
            assertEquals(oracle.indirectHits, recorded.indirectHits)
            assertEquals(oracle.staleHitProbes, recorded.staleHitProbes)
            assertEquals(oracle.memoryLines, recorded.memoryLines)
            assertEquals(oracle.irrelevantLines, recorded.irrelevantLines)
            assertEquals(oracle.branchLeaks, recorded.branchLeaks)
            assertEquals(oracle.insertedMain, recorded.insertedMain)
            assertEquals(oracle.storeAtEnd, recorded.storeAtEnd)
            assertEquals(oracle.maxTotalTokens, recorded.maxTotalTokens)
            assertEquals(oracle.minTruncated, recorded.minTruncated)
            assertEquals(oracle.oldWorksActive, recorded.oldWorksActive)
            assertEquals(oracle.lockMisfires, recorded.lockMisfires)
        }

    @Test
    fun tamperedExtractDigestStopsReplay() =
        runBlocking {
            val log = LongMemoryLiveRun.record("synthetic-oracle") { system, user -> reply(system, user) }
            val tampered =
                log.copy(
                    batches =
                        log.batches.mapIndexed { index, batch ->
                            if (index == 0) batch.copy(extractDigest = "0".repeat(64)) else batch
                        },
                )
            try {
                LongMemoryRecordedRun.replay(tampered)
                fail("改了 digest 还继续回放")
            } catch (stopped: ReplayStopped) {
                assertTrue(stopped.message.orEmpty().contains("digest"))
            }
        }

    private suspend fun reply(
        system: String,
        user: String,
    ): String {
        if (system == ExtractPrompts.LINK) return "{\"links\":[]}"
        val script = LongMemoryBatches.all().first { it.dialogue == user }
        val items = LongMemoryFixture.facts.filter { LongMemoryRunner.batchEnd(it.turn) == script.endTurn }
        val facts =
            items.joinToString(",") { planned ->
                val fact = planned.fact
                "{\"subject\":\"" + fact.subject +
                    "\",\"relation\":\"" + fact.relation +
                    "\",\"object\":\"" + fact.objectText +
                    "\",\"type\":\"" + fact.type +
                    "\",\"raw\":\"" + fact.raw +
                    "\",\"importance\":" + fact.importance + "}"
            }
        return "{\"facts\":[" + facts + "]}"
    }
}
