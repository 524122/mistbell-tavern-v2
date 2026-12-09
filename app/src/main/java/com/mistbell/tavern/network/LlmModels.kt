package com.mistbell.tavern.network

/**
 * 一次对话请求：按 OpenAI 兼容的形状组织消息。
 */
data class LlmRequest(
    val messages: List<LlmMessage>,
    val temperature: Float? = null,
    /** 评测录制时关掉思考。日常对话不传，请求体里也就没有这个字段。 */
    val disableThinking: Boolean = false,
)

/**
 * 一条消息。
 *
 * role 用字符串（system / user / assistant），与各家兼容端点的字段名一致，
 * 不在本地另造一套枚举再翻译。
 */
data class LlmMessage(
    val role: String,
    val content: String,
)

/**
 * 流式返回的一小段文本。
 *
 * done 为 true 表示这条是收尾信号，之后不会再有内容。
 */
data class LlmChunk(
    val content: String,
    val done: Boolean = false,
)
