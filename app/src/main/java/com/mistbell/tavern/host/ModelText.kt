package com.mistbell.tavern.host

import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import com.mistbell.tavern.network.LlmRequest

/**
 * 把流式接口收成一整段文本。
 *
 * 抽取和对照不需要逐字上屏，但不再加一套非流式客户端：HTTP 栈保持只有一套。
 */
object ModelText {
    suspend fun collect(
        client: LlmClient,
        messages: List<LlmMessage>,
        temperature: Float? = null,
        disableThinking: Boolean = false,
    ): String {
        val request =
            LlmRequest(
                messages = messages,
                temperature = temperature,
                disableThinking = disableThinking,
            )
        val text = StringBuilder()
        client.stream(request).collect { chunk ->
            if (!chunk.done) text.append(chunk.content)
        }
        return text.toString()
    }
}
