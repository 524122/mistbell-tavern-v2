package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.interop.CharacterCard

/**
 * 宏渲染的上下文：一次渲染要用的全部取值。
 *
 * 只放确定性字段：卡字段与用户昵称。时间、随机、变量、条件类宏不进这里——
 * 它们会让"同一输入同一提示词"不成立，而评测回放靠的正是这一点。
 */
data class MacroContext(
    val charName: String,
    val userName: String,
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    val exampleMessage: String = "",
    val systemPrompt: String = "",
    val postHistoryInstructions: String = "",
    val characterVersion: String = "",
) {
    companion object {
        /** 从角色卡与用户昵称拼出上下文；卡字段原样给，替换由 MacroEngine 做。 */
        fun of(
            card: CharacterCard,
            userName: String,
        ): MacroContext {
            return MacroContext(
                charName = card.name,
                userName = userName,
                description = card.description,
                personality = card.personality,
                scenario = card.scenario,
                exampleMessage = card.exampleMessage,
                systemPrompt = card.systemPrompt,
                postHistoryInstructions = card.postHistoryInstructions,
                characterVersion = card.characterVersion,
            )
        }
    }
}

/** 一次渲染的结果。 */
data class MacroResult(
    val text: String,
    /** 发生替换的宏名（小写、去重、按首次出现顺序）。 */
    val replaced: List<String>,
    /**
     * 没被替换的宏名（原样留在文本里，按首次出现顺序去重）。
     *
     * 包含两类：酒馆有但本应用不做的（时间、随机、变量、条件、斜杠命令专用），
     * 以及完全不认识的。两种都原样保留，绝不吞掉用户写的内容。
     */
    val unknown: List<String>,
)

/**
 * 宏引擎：把文本里的 {{宏}} 换成确定的值。
 *
 * 只做确定性文本替换，宏名与语义按 SillyTavern 官方文档核实：
 * - 宏名大小写不敏感，宏名两侧的空白忽略；
 * - 认这些：char / user / description / personality / scenario / mesExamples / mesExamplesRaw /
 *   charVersion / charPrompt / charJailbreak / newline / noop / trim；
 * - 不认的一律原样保留并记进 [MacroResult.unknown]：时间与随机类会破坏可复现性，
 *   变量与条件类不在 M2 范围，pipe 是斜杠命令批处理专用的（文档原话，不是字面竖线）。
 *
 * 与酒馆的三处已知差异（都没在真实酒馆里核实过）：
 * - 不做嵌套展开：单次 pass，替换值里的 {{...}} 不再展开，避免循环；
 * - 不认 USER / BOT 这两个不带花括号的旧别名，替换它们会改掉正文里的普通单词；
 * - mesExamples 给的是卡里的原始示例文本，酒馆会按 instruct 格式再包一层。
 */
object MacroEngine {
    private const val OPEN = "{{"
    private const val CLOSE = "}}"
    private const val ESCAPE = '\\'
    private const val TRIM = "trim"
    private const val NOT_FOUND = -1

    fun render(
        text: String,
        context: MacroContext,
    ): MacroResult {
        val renderer = Renderer(context)
        var index = 0
        var done = false
        while (!done) {
            val start = text.indexOf(OPEN, index)
            val close = if (start < 0) NOT_FOUND else findClose(text, start)
            if (close < 0) {
                // 后面没有成对的 }} 了：剩下的按字面量输出，不当宏处理。
                renderer.append(text.substring(index))
                done = true
            } else {
                index = renderer.token(text, index, start, close)
            }
        }
        return MacroResult(renderer.out.toString(), renderer.replaced.toList(), renderer.unknown.toList())
    }

    /**
     * 找与 start 处的 {{ 配对的 }}：按嵌套深度数，这样 {{getvar::{{char}}_mood}} 整个算一个宏。
     *
     * 不这么做的话，扫描会在内层的 }} 处截断：文本照样原样保留，
     * 但记下来的未知宏名是半截的，用户在溯源里看到会对不上自己写的东西。
     */
    private fun findClose(
        text: String,
        start: Int,
    ): Int {
        var depth = 0
        var index = start
        var found = NOT_FOUND
        while (index < text.length && found == NOT_FOUND) {
            if (text.startsWith(OPEN, index)) {
                depth++
                index += OPEN.length
            } else if (text.startsWith(CLOSE, index)) {
                depth--
                index += CLOSE.length
                if (depth == 0) found = index - CLOSE.length
            } else {
                index++
            }
        }
        return found
    }

    /** 一次渲染的累积状态：输出、替换记录、未知宏，以及 trim 留下的"下一段去掉开头换行"。 */
    private class Renderer(private val context: MacroContext) {
        val out = StringBuilder()
        val replaced = LinkedHashSet<String>()
        val unknown = LinkedHashSet<String>()
        private var trimLeadingNewlines = false

        fun append(chunk: String) {
            if (chunk.isEmpty()) return
            val piece = if (trimLeadingNewlines) chunk.trimStart('\n', '\r') else chunk
            if (piece.isNotEmpty()) trimLeadingNewlines = false
            out.append(piece)
        }

        /** {{trim}}：去掉这个宏前后的换行（文档原话"trims newlines surrounding this macro"）。 */
        fun trim() {
            var end = out.length
            while (end > 0 && (out[end - 1] == '\n' || out[end - 1] == '\r')) end--
            out.setLength(end)
            trimLeadingNewlines = true
        }

        /** 处理一个成对的 {{...}}，返回下一个扫描起点。 */
        fun token(
            text: String,
            from: Int,
            start: Int,
            close: Int,
        ): Int {
            val tokenEnd = close + CLOSE.length
            val escaped = start > 0 && text[start - 1] == ESCAPE
            if (escaped) {
                // 反斜杠转义：整段按字面量输出，只去掉那个反斜杠。
                append(text.substring(from, start - 1))
                append(text.substring(start, tokenEnd))
            } else {
                append(text.substring(from, start))
                resolve(text, start, close)
            }
            return tokenEnd
        }

        private fun resolve(
            text: String,
            start: Int,
            close: Int,
        ) {
            val inner = text.substring(start + OPEN.length, close).trim()
            val name = inner.lowercase()
            val value = valueOf(name)
            when {
                name == TRIM -> trim()
                value != null -> {
                    replaced += name
                    append(value)
                }
                else -> {
                    unknown += inner
                    append(text.substring(start, close + CLOSE.length))
                }
            }
        }

        private fun valueOf(name: String): String? {
            return when (name) {
                "char" -> context.charName
                "user" -> context.userName
                "description" -> context.description
                "personality" -> context.personality
                "scenario" -> context.scenario
                "mesexamples" -> context.exampleMessage
                "mesexamplesraw" -> context.exampleMessage
                "charversion" -> context.characterVersion
                "charprompt" -> context.systemPrompt
                "charjailbreak" -> context.postHistoryInstructions
                "newline" -> "\n"
                "noop" -> ""
                else -> null
            }
        }
    }
}
