package com.mistbell.tavern.data.memory

import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.host.ModelText
import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 132 轮长会话真实录制。checkAll 不传 -Pmistbell.eval.live=1 时跳过，不打网络。
 * 密钥只从 MISTBELL_EVAL_API_KEY 读，不写进仓库或日志；402 / 401008 立刻停止。
 */
class LongMemoryLiveRecordTest {
    @Test
    fun recordLongSessionThenReplayOffline() =
        runBlocking {
            assumeTrue(System.getProperty(LIVE) == "1")
            val creds = credentials()
            val client = LlmClient(http(), creds.baseUrl, creds.model, creds.key)
            val disableThinking = System.getenv("MISTBELL_EVAL_DISABLE_THINKING") != "0"
            val log =
                LongMemoryLiveRun.record(creds.model) { system, user ->
                    ask(client, system, user, disableThinking, creds)
                }
            val result = LongMemoryRecordedRun.replay(log)
            val summary = LongMemoryReport.writeRecorded(result, log.model)
            val scored =
                log.copy(
                    targetHits = summary.targetHits,
                    targetChecks = summary.targetChecks,
                    indirectHits = summary.indirectHits,
                    indirectTerms = summary.indirectTerms,
                    staleHitProbes = summary.staleHitProbes,
                    staleProbes = summary.staleProbes,
                )
            val text = LongMemoryLogs.encode(scored)
            write(reportFile("long-extraction-log.json"), text)
            write(fixtureFile(), text)
            assertEquals(LongMemoryFixture.TURNS, scored.turns)
            assertEquals(LongMemoryFixture.TURNS / LongMemoryFixture.INTERVAL, scored.batches.size)
            assertEquals(scored.targetHits, summary.targetHits)
        }

    private suspend fun ask(
        client: LlmClient,
        system: String,
        user: String,
        disableThinking: Boolean,
        creds: Credentials,
    ): String {
        val messages = listOf(LlmMessage(PromptRoles.SYSTEM, system), LlmMessage(PromptRoles.USER, user))
        val outcome = runCatching { ModelText.collect(client, messages, TEMPERATURE, disableThinking) }
        val error = outcome.exceptionOrNull() ?: return outcome.getOrThrow()
        val message = error.message.orEmpty().replace(creds.key, "sk-***")
        if (message.contains("402") || message.contains("401008")) throw EvalStopped(message)
        throw IllegalStateException(message)
    }

    private fun credentials(): Credentials {
        val key = System.getenv("MISTBELL_EVAL_API_KEY").orEmpty()
        val base = System.getenv("MISTBELL_EVAL_BASE_URL").orEmpty()
        val model = System.getenv("MISTBELL_EVAL_MODEL").orEmpty()
        check(key.isNotBlank()) { "MISTBELL_EVAL_API_KEY 没有设置。不要把密钥写进仓库或对话。" }
        check(base.isNotBlank()) { "MISTBELL_EVAL_BASE_URL 没有设置。" }
        check(model.isNotBlank()) { "MISTBELL_EVAL_MODEL 没有设置。" }
        return Credentials(key, base, model)
    }

    private fun http(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build()

    private fun write(
        file: File,
        text: String,
    ) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun reportFile(name: String): File = File(moduleRoot(), "build/reports/memory-eval/$name")

    private fun fixtureFile(): File = File(moduleRoot(), "src/test/resources/fixtures/long-memory-log.json")

    private fun moduleRoot(): File = if (File("src/main").isDirectory) File(".") else File("app")

    private data class Credentials(
        val key: String,
        val baseUrl: String,
        val model: String,
    )

    private class EvalStopped(message: String) : IllegalStateException(message)

    private companion object {
        const val LIVE = "mistbell.eval.live"
        const val TEMPERATURE = 0f
        const val CONNECT_SECONDS = 30L
        const val READ_SECONDS = 120L
    }
}
