package com.mistbell.tavern.network

import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException

/**
 * 自研的模型客户端：只做 OpenAI 兼容的流式对话。
 *
 * 为什么自己写而不是引 SDK：老仓库被 openai-kotlin 的 Ktor 栈坑过——
 * 引入第二套 HTTP 栈之后，自定义端点与代理的行为就不好控了。
 * 这里只在已有的 OkHttp 上加一层 SSE，HTTP 栈始终只有一套。
 */
class LlmClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String,
    private val model: String,
    private val apiKey: String,
) {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    /**
     * 发起一次流式对话。
     *
     * 取消语义：调用方取消收集即中断请求，已经收到的片段留在调用方手里
     * （旧仓库的规矩：部分回复要落库，不做失败回滚）。
     */
    fun stream(request: LlmRequest): Flow<LlmChunk> =
        callbackFlow {
            val scope = this
            val eventSource =
                EventSources.createFactory(httpClient).newEventSource(
                    Request.Builder()
                        .url(endpoint())
                        .addHeader("Authorization", "Bearer " + apiKey)
                        .post(body(request))
                        .build(),
                    Listener(scope),
                )
            awaitClose { eventSource.cancel() }
        }

    private fun endpoint(): String = baseUrl.trimEnd('/') + CHAT_COMPLETIONS_PATH

    private fun body(request: LlmRequest): RequestBody = bodyJson(request).toRequestBody(JSON_MEDIA_TYPE)

    private fun bodyJson(request: LlmRequest): String =
        buildJsonObject {
            put("model", JsonPrimitive(model))
            put("stream", JsonPrimitive(true))
            request.temperature?.let { put("temperature", JsonPrimitive(it)) }
            if (request.disableThinking) {
                put("thinking", buildJsonObject { put("type", JsonPrimitive("disabled")) })
            }
            put(
                "messages",
                JsonArray(
                    request.messages.map { message ->
                        buildJsonObject {
                            put("role", JsonPrimitive(message.role))
                            put("content", JsonPrimitive(message.content))
                        }
                    },
                ),
            )
        }.toString()

    private inner class Listener(
        private val scope: ProducerScope<LlmChunk>,
    ) : EventSourceListener() {
        override fun onEvent(
            eventSource: EventSource,
            id: String?,
            type: String?,
            data: String,
        ) {
            if (data == DONE_MARKER) {
                scope.trySend(LlmChunk(content = "", done = true))
                scope.close()
                return
            }
            val content = extractContent(data) ?: return
            if (content.isNotEmpty()) {
                scope.trySend(LlmChunk(content = content))
            }
        }

        override fun onFailure(
            eventSource: EventSource,
            t: Throwable?,
            response: Response?,
        ) {
            val fallback = response?.let { readJsonFallback(it) }
            if (fallback != null) {
                scope.trySend(LlmChunk(content = fallback))
                scope.trySend(LlmChunk(content = "", done = true))
                scope.close()
                return
            }
            scope.close(failure(t, response))
        }

        /**
         * 连本机或局域网失败时补一句说明。
         *
         * Android 16 起这类地址要「本地网络访问」权限：没给就只看到一条连接超时，
         * 界面上看不出是权限的事。
         */
        private fun failure(
            cause: Throwable?,
            response: Response?,
        ): Throwable {
            if (cause !is IOException) {
                return cause ?: IOException("模型请求失败：" + (response?.code?.toString() ?: "未知状态"))
            }
            val text = cause.message.orEmpty()
            return if (LocalEndpoint.isLocal(baseUrl)) IOException(text + LocalEndpoint.HINT) else cause
        }

        override fun onClosed(eventSource: EventSource) {
            scope.close()
        }
    }

    /**
     * 有些兼容网关不返回 SSE，而是一次性返回 application/json。
     * 这里兜底解析它，让流式界面至少能显示整段内容。
     */
    private fun readJsonFallback(response: Response): String? {
        val contentType = response.header("Content-Type").orEmpty()
        if (!contentType.contains(JSON_CONTENT_TYPE)) return null
        return response.body?.string()?.let { extractContent(it) }
    }

    private fun extractContent(data: String): String? {
        val root = runCatching { json.parseToJsonElement(data) }.getOrNull() as? JsonObject
        val choices = root?.get("choices") as? JsonArray
        val first = choices?.firstOrNull() as? JsonObject
        return textOf(first?.get("delta")) ?: textOf(first?.get("message"))
    }

    private fun textOf(node: JsonElement?): String? {
        val obj = node as? JsonObject
        val content = obj?.get("content") as? JsonPrimitive
        return content?.contentOrNull
    }

    private companion object {
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"
        const val DONE_MARKER = "[DONE]"
        const val JSON_CONTENT_TYPE = "application/json"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
