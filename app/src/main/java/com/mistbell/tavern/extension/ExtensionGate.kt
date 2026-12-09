package com.mistbell.tavern.extension

import com.mistbell.tavern.data.prompt.TokenEstimator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class GateRequest(
    val entry: String,
    val response: JsonObject,
    val inputChars: Int = 0,
    val messageIds: Set<Long> = emptySet(),
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
) {
    private companion object {
        const val DEFAULT_MAX_TOKENS = 300
    }
}

/**
 * 扩展点 v1 的宿主校验。
 *
 * 沙箱运行时还没放进来。这一层先卡住席位、历史改写、控制字符和越界引用，
 * 扩展即使以后能跑，也过不了这些口。
 */
object ExtensionGate {
    const val SPIKE = "chicory-not-adopted"

    const val SPIKE_REASON = "minSdk 26 低于 Chicory 已测的 API 33，本仓库还没有设备探针，不把运行时放进依赖。"

    private const val CONTRIBUTE = "contribute"
    private const val TRANSFORM = "transform"
    private const val PROPOSE = "proposeFacts"
    private const val MODEL_CALL = "requestModelCall"
    private const val ALLOWED_SLOT = "POST_HISTORY"
    private const val ALLOWED_SCOPE = "user_input"
    private const val HISTORY = "history"
    private const val GROWTH = 2

    fun check(request: GateRequest): String? {
        return when (request.entry) {
            CONTRIBUTE -> contribute(request)
            TRANSFORM -> transform(request)
            PROPOSE -> propose(request)
            MODEL_CALL -> "扩展不能自己调模型"
            else -> "不认识的扩展点"
        }
    }

    private fun contribute(request: GateRequest): String? {
        val items = request.response["contributions"] as? JsonArray ?: return "缺少贡献列表"
        val problem = items.firstNotNullOfOrNull { pieceProblem(it, request.maxTokens) }
        val total =
            items.mapNotNull { element -> (element as? JsonObject)?.text("text") }.sumOf { text ->
                TokenEstimator.estimate(text)
            }
        return problem ?: if (total > request.maxTokens) "总 token 超过上限" else null
    }

    private fun transform(request: GateRequest): String? {
        val scope = request.response.text("scope")
        val output = request.response.text("text")
        val limit = request.inputChars.coerceAtLeast(1) * GROWTH
        return when {
            output == null -> "缺少文本"
            scope == HISTORY -> "不改历史"
            scope != ALLOWED_SCOPE -> "作用域不在白名单"
            output.length > limit -> "输出超过倍数上限"
            hasControl(output) -> "含有控制字符"
            else -> null
        }
    }

    private fun propose(request: GateRequest): String? {
        val facts = request.response["facts"] as? JsonArray ?: return "缺少事实"
        return facts.firstNotNullOfOrNull { factProblem(it, request.messageIds) }
    }

    private fun pieceProblem(
        element: JsonElement,
        maxTokens: Int,
    ): String? {
        val obj = element as? JsonObject
        val text = obj?.text("text")
        return when {
            obj == null -> "贡献不是对象"
            obj.text("slot") != ALLOWED_SLOT -> "席位不在白名单"
            text == null -> "缺少文本"
            hasControl(text) -> "含有控制字符"
            TokenEstimator.estimate(text) > maxTokens -> "超过 token 上限"
            else -> null
        }
    }

    private fun factProblem(
        element: JsonElement,
        messageIds: Set<Long>,
    ): String? {
        val obj = element as? JsonObject
        val id = obj?.text("sourceMessageId")?.toLongOrNull()
        return when {
            obj == null -> "事实不是对象"
            id == null || id !in messageIds -> "引用的消息不存在"
            else -> null
        }
    }

    private fun hasControl(text: String): Boolean = text.any { char -> char < ' ' && char != '\n' && char != '\t' }
}

private fun JsonObject.text(key: String): String? {
    val value = this[key] as? JsonPrimitive ?: return null
    return value.content
}
