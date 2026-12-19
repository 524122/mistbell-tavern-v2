package com.mistbell.tavern.eval.story

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 判定分支的覆盖检查。
 *
 * 脚本夹具必须同时落在成功支与失败支，两个方向的叙事矛盾都要能被抓住；
 * 模型回写占位符时，宿主的结果句只能出现一次，下一轮也不该再讲一遍。
 */
class StoryEvalCheckBranchTest {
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
    fun bothCheckBranchesAreCovered() =
        runTest {
            val outcomes = StoryEvalScenarios.all.flatMap { run(it) }.mapNotNull { it.checkOutcome }
            assertTrue("成功支要有一例", outcomes.any { it })
            assertTrue("失败支要有一例", outcomes.any { !it })
        }

    @Test
    fun failureBranchWritesStateAndPlayerView() =
        runTest {
            val failure = run(StoryEvalScenarios.compliant).first { it.checkOutcome == false }
            assertEquals("75", failure.cells["vigor"])
            assertEquals("false", failure.cells["tracks_visible"])
            assertTrue(failure.stateSummary.contains("体力 75"))
        }

    @Test
    fun contradictingFailureIsCaught() =
        runTest {
            val metrics = StoryEvalScore.of(run(StoryEvalScenarios.contradictingFail))
            assertTrue(metrics.contradictions >= 1)
            assertTrue(metrics.notes.any { it.contains("判定失败，正文写成成功") })
        }

    @Test
    fun echoedPlaceholderIsSwappedOnce() =
        runTest {
            val evidences = run(StoryEvalScenarios.echoing)
            val turn = evidences.first { it.checkOutcome == false }
            val sentence = requireNotNull(turn.checkSentence)
            val stored = requireNotNull(turn.storedText)
            assertEquals("结果句只能出现一次", 1, stored.split(sentence).size - 1)
            assertFalse("占位符不该原样入库", stored.contains("[[check:"))
            val next = evidences[evidences.indexOf(turn) + 1]
            assertFalse("讲过之后下一轮不该再带判定", next.requestHasCheck)
        }

    @Test
    fun contradictionInsideAdoptionWindowIsCounted() =
        runTest {
            val metrics = StoryEvalScore.of(run(StoryEvalScenarios.adopted))
            assertTrue("采纳之后要能算出窗口", metrics.adoptWindowTurns >= 1)
            assertTrue("窗口里的矛盾要算进去", metrics.adoptWindowContradictions >= 1)
        }

    private suspend fun run(scenario: StoryEvalScenario): List<StoryEvalEvidence> =
        StoryEvalHarness(scenario, StoryEvalTarget.Scripted(server)).run()
}
