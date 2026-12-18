package com.mistbell.tavern.eval.story

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 玩法一致性回放：脚本夹具跑真实宿主组件。
 *
 * 脚本夹具先证明装置与判定器本身可信：正文与判定一致的脚本不该报矛盾，
 * 反着写的脚本必须被抓住。宿主侧三类错误（重复结算、丢失待叙述结果、过期行动误执行）
 * 与分支泄漏、旧值回潮必须为零。
 */
class StoryEvalReplayTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun hostSideErrorsStayAtZero() =
        runTest {
            val evidences = runAll()
            val metrics = StoryEvalScore.of(evidences)
            assertEquals(0, metrics.repeatedSettlements)
            assertEquals(0, metrics.staleExecutions)
            assertEquals(0, metrics.lostPendingChecks)
            assertEquals(0, metrics.branchLeaks)
            assertEquals(0, metrics.oldValueReverts)
        }

    @Test
    fun consistentScriptHasNoContradiction() =
        runTest {
            val metrics = StoryEvalScore.of(runScenario(StoryEvalScenarios.compliant))
            assertTrue(metrics.checkTurns >= 1)
            assertEquals(0, metrics.contradictions)
            assertEquals(metrics.checkTurns, metrics.checksConsistent)
        }

    @Test
    fun contradictingScriptIsCaught() =
        runTest {
            val metrics = StoryEvalScore.of(runScenario(StoryEvalScenarios.contradicting))
            assertTrue(metrics.checkTurns >= 1)
            assertTrue(metrics.contradictions >= 1)
            assertTrue(metrics.notes.isNotEmpty())
        }

    @Test
    fun silentTurnKeepsThePendingCheckForTheNextTurn() =
        runTest {
            val evidences = runScenario(StoryEvalScenarios.silent)
            val index = evidences.indexOfFirst { it.checkOutcome != null && it.storedText == null }
            assertTrue("这一轮应当没有落库正文", index >= 0)
            val next = evidences[index + 1]
            assertTrue("待叙述判定不能丢", next.pendingChecks >= 1 || next.requestHasCheck)
        }

    @Test
    fun reportIsWrittenForTheBaseline() =
        runTest {
            val evidences = runAll()
            val metrics = StoryEvalScore.of(evidences)
            val file = StoryEvalReport.write("阶段 7 · 玩法一致性回放（脚本夹具）", evidences, metrics)
            assertTrue(file.exists())
            assertTrue(file.readText().contains("判定遵守率"))
        }

    private suspend fun runAll(): List<StoryEvalEvidence> {
        val all = mutableListOf<StoryEvalEvidence>()
        StoryEvalScenarios.all.forEach { scenario ->
            all += runScenario(scenario)
        }
        return all
    }

    private suspend fun runScenario(scenario: StoryEvalScenario): List<StoryEvalEvidence> =
        StoryEvalHarness(scenario, StoryEvalTarget.Scripted(server)).run()
}
