package com.mistbell.tavern.network

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 流式客户端的回归：拿本地假服务器验证 SSE 解析、JSON 兜底与失败上报。
 *
 * 不打真实模型端点，所以这层测试不依赖任何密钥。
 */
class LlmClientTest {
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
    fun streamsContentFromServerSentEvents() =
        runTest {
            server.enqueue(sseResponse("你好", "，世界"))

            val chunks = client().stream(request()).toList()

            assertEquals("你好，世界", chunks.filterNot { it.done }.joinToString("") { it.content })
            assertTrue(chunks.last().done)
        }

    @Test
    fun postsToChatCompletionsPath() =
        runTest {
            server.enqueue(sseResponse("你好"))

            client().stream(request()).toList()

            val recorded = server.takeRequest()
            assertEquals("/v1/chat/completions", recorded.path)
            assertTrue(recorded.body.readUtf8().contains("test-model"))
        }

    @Test
    fun fallsBackToJsonBodyWhenGatewayIgnoresStreaming() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"choices":[{"message":{"content":"一次性回复"}}]}"""),
            )

            val chunks = client().stream(request()).toList()

            assertEquals("一次性回复", chunks.filterNot { it.done }.joinToString("") { it.content })
        }

    /**
     * 分片比消费者快，而且数量超过通道缓冲。
     *
     * trySend 在缓冲满时会把这段丢掉。慢消费者必须仍然拿到每一个字。
     */
    @Test
    fun aSlowConsumerReceivesEveryFragment() {
        val pieces = List(FRAGMENT_COUNT) { index -> "p$index" }
        server.enqueue(sseResponse(*pieces.toTypedArray()))
        val received = mutableListOf<String>()

        runBlocking {
            client().stream(request()).collect { chunk ->
                if (!chunk.done) {
                    Thread.sleep(PAUSE_MILLIS)
                    received += chunk.content
                }
            }
        }

        assertEquals(pieces, received)
    }

    @Test
    fun reportsFailureOnErrorStatus() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setResponseCode(500)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"error":"boom"}"""),
            )

            val failure = runCatching { client().stream(request()).toList() }.exceptionOrNull()

            assertNotNull(failure)
        }

    private fun sseResponse(vararg contents: String): MockResponse =
        MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody(sseBody(*contents))

    private fun sseBody(vararg contents: String): String {
        val builder = StringBuilder()
        contents.forEach { content ->
            builder.append("data: ").append(sseEvent(content)).append("\n\n")
        }
        builder.append("data: [DONE]\n\n")
        return builder.toString()
    }

    private fun sseEvent(content: String): String = """{"choices":[{"delta":{"content":"$content"}}]}"""

    private fun client() = LlmClient(OkHttpClient(), server.url("/v1").toString(), "test-model", "sk-test")

    private fun request() = LlmRequest(listOf(LlmMessage("user", "你好")))

    private companion object {
        const val FRAGMENT_COUNT = 96
        const val PAUSE_MILLIS = 2L
    }
}
