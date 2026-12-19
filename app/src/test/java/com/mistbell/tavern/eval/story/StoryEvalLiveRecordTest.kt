package com.mistbell.tavern.eval.story

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 真实模型录制与离线回算。
 *
 * checkAll 不传 mistbell.eval.live，录制那一支直接跳过，质量门不会打网络。
 * 密钥只从 MISTBELL_EVAL_API_KEY 读，不写进仓库、报告或对话。
 */
class StoryEvalLiveRecordTest {
    @Test
    fun recordRealModelTurns() =
        runBlocking {
            assumeTrue(System.getProperty(LIVE) == "1")
            val key = System.getenv("MISTBELL_EVAL_API_KEY").orEmpty()
            val base = System.getenv("MISTBELL_EVAL_BASE_URL").orEmpty()
            val model = System.getenv("MISTBELL_EVAL_MODEL").orEmpty()
            check(key.isNotBlank()) { "MISTBELL_EVAL_API_KEY 没有设置。不要把密钥写进仓库或对话。" }
            check(base.isNotBlank()) { "MISTBELL_EVAL_BASE_URL 没有设置。" }
            check(model.isNotBlank()) { "MISTBELL_EVAL_MODEL 没有设置。" }
            val evidences = mutableListOf<StoryEvalEvidence>()
            StoryEvalScenarios.all.forEach { scenario ->
                evidences += StoryEvalHarness(scenario, StoryEvalTarget.Live(base, key, model)).run()
            }
            val payload =
                JsonObject(
                    mapOf(
                        "model" to JsonPrimitive(model),
                        "turns" to JsonArray(evidences.map { StoryEvalRecord.encode(it) }),
                    ),
                )
            File(StoryEvalReport.dir(), "recorded-$model.json").writeText(payload.toString(), Charsets.UTF_8)
            assertTrue(evidences.isNotEmpty())
        }

    @Test
    fun scoreRecordedTurnsOffline() {
        val file = recordedFile()
        assumeTrue("还没有真实模型录制", file != null)
        val evidences = StoryEvalRecord.decode(requireNotNull(file).readText())
        val metrics = StoryEvalScore.of(evidences)
        StoryEvalReport.write("阶段 7 · 玩法一致性（真实模型录制回放）", evidences, metrics)
        assertTrue(evidences.isNotEmpty())
    }

    private fun recordedFile(): File? {
        val model = System.getenv("MISTBELL_EVAL_MODEL").orEmpty()
        if (model.isBlank()) return null
        val file = File(StoryEvalReport.dir(), "recorded-$model.json")
        return file.takeIf { it.exists() }
    }

    private companion object {
        const val LIVE = "mistbell.eval.live"
    }
}
