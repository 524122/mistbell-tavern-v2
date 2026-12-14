package com.mistbell.tavern.data.memory

import com.mistbell.tavern.core.PhaseDigest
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
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 12 段真实模型录制。
 *
 * checkAll 不传 mistbell.eval.live，这一支直接跳过，质量门不会打网络。
 * 402 或 401008 立刻停止，已经录下的批次留在 build 报告里。密钥只从环境变量读。
 */
class MemoryLiveRecordTest {
    @Test
    fun recordSessionsThenReplayOffline() =
        runBlocking {
            assumeTrue(System.getProperty(LIVE) == "1")
            val creds = credentials()
            val scripts = RecordedSessions.select(System.getenv("MISTBELL_EVAL_SESSIONS"))
            val logged = record(creds, scripts)
            val score = RecordedScores.replay(logOf(creds.model, logged, SessionScore(0, 0, 0, 0)))
            val text = ExtractionLogs.encode(logOf(creds.model, logged, score))
            write(reportFile("extraction-log.json"), text)
            writeReport(creds.model, scripts.size, score)
            if (scripts.size == RecordedSessions.COUNT && System.getenv("MISTBELL_EVAL_SESSIONS").isNullOrBlank()) {
                write(fixtureFile(), text)
            }
            assertEquals(scripts.size, logged.size)
            assertEquals(score.hits, RecordedScores.replay(ExtractionLogs.decode(text)).hits)
        }

    private suspend fun record(
        creds: Credentials,
        scripts: List<SessionScript>,
    ): List<LoggedSession> {
        val client = LlmClient(http(), creds.baseUrl, creds.model, creds.key)
        val disableThinking = System.getenv("MISTBELL_EVAL_DISABLE_THINKING") != "0"
        val logged = mutableListOf<LoggedSession>()
        scripts.forEach { script ->
            val output = ask(client, script, creds, disableThinking, logged)
            logged += loggedSession(script, output)
            write(reportFile("extraction-log.json"), ExtractionLogs.encode(logOf(creds.model, logged, EMPTY)))
        }
        return logged
    }

    private suspend fun ask(
        client: LlmClient,
        script: SessionScript,
        creds: Credentials,
        disableThinking: Boolean,
        logged: List<LoggedSession>,
    ): String {
        val messages =
            listOf(
                LlmMessage(PromptRoles.SYSTEM, ExtractPrompts.EXTRACT),
                LlmMessage(PromptRoles.USER, script.dialogue),
            )
        val outcome =
            runCatching {
                ModelText.collect(client, messages, TEMPERATURE, disableThinking)
            }
        val error = outcome.exceptionOrNull()
        if (error == null) return outcome.getOrThrow()
        if (error is IOException) {
            stop(creds, logged, error)
        }
        throw error
    }

    private fun stop(
        creds: Credentials,
        logged: List<LoggedSession>,
        error: IOException,
    ): Nothing {
        val message = scrub(error.message.orEmpty(), creds.key)
        write(reportFile("extraction-log.json"), ExtractionLogs.encode(logOf(creds.model, logged, EMPTY)))
        if (quota(message)) throw EvalStopped(message)
        throw IOException(message)
    }

    private fun loggedSession(
        script: SessionScript,
        output: String,
    ): LoggedSession {
        return LoggedSession(
            id = script.id,
            dialogue = script.dialogue,
            output = output,
            promptDigest = PhaseDigest.of(ExtractPrompts.EXTRACT, script.dialogue),
            expects = script.expects,
        )
    }

    private fun logOf(
        model: String,
        logged: List<LoggedSession>,
        score: SessionScore,
    ): ExtractionLog {
        return ExtractionLog(model, score.hits, score.stale, score.noise, logged)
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

    private fun scrub(
        message: String,
        key: String,
    ): String {
        if (key.isBlank()) return message
        return message.replace(key, "sk-***")
    }

    private fun quota(message: String): Boolean = message.contains("402") || message.contains("401008")

    private fun http(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private fun writeReport(
        model: String,
        sessions: Int,
        score: SessionScore,
    ) {
        val text =
            """
            # 会话记忆 RECORDED

            真实模型 `$model`。每段对话 3 条用户消息，抽一次。回放先比 EXTRACT 的 promptDigest。

            - 会话：$sessions
            - 探针：${score.probes}
            - 关键词命中：${score.hits}
            - 旧的 likes 春雨仍有效：${score.stale}
            - 短对话关键词探针里出现路灯：${score.noise}

            命中和路灯次数都来自这 12 段、每段 3 条用户消息的短对话，全部处于同一抽取批次。
            路灯次数是关键词探针注入块里出现「路灯」的次数。
            长期要回答的是：早期消息退出上下文后，玩家换一种说法提起旧事，相关事实还能否进入提示词。
            长期命中率和噪声率留待有相应语料和录制预算后再实测。
            """.trimIndent() + "\n"
        write(reportFile("report-recorded.md"), text)
    }

    private fun write(
        file: File,
        text: String,
    ) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private fun reportFile(name: String): File = File(moduleRoot(), "build/reports/memory-eval/$name")

    private fun fixtureFile(): File = File(moduleRoot(), "src/test/resources/fixtures/extraction-log.json")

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
        val EMPTY = SessionScore(0, 0, 0, 0)
    }
}
