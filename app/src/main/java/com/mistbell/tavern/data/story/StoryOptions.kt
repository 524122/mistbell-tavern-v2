package com.mistbell.tavern.data.story

import com.mistbell.tavern.core.Digest
import com.mistbell.tavern.core.Ledger
import com.mistbell.tavern.core.LedgerBody
import com.mistbell.tavern.core.LedgerEntry
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Phase

/**
 * 从主回复末尾拆出玩家可选的下一句。
 *
 * 选项写在正文后面的固定块里，标记必须自己占一行。
 * 解析失败时整段原文都留着：以前是「丢掉标记之后的全部文字」，模型在正文里提了一句标记、
 * 或者块后面还跟着正文时，那段文字会从界面、历史、抽取和世界书扫描里一起消失，没人看得出来。
 * 没有这个块的普通回复不算失败。
 */
data class ParsedOptions(
    val prose: String,
    val choices: List<String>,
    val attempted: Boolean,
    val parsed: Boolean,
)

object StoryOptions {
    const val OPEN = "```mistbell-options"

    /**
     * 放在后置指令之后。模型不写这个块时，界面就只有正文。
     * 示例和真实块用同一开头，解析器只认回复末尾，不会把这段说明本身当成选项。
     */
    val GUIDE: String =
        """
        若这一轮适合让玩家选下一步，在回复最后单独附上选项块，正文里不要再列选项。
        没有合适的选择就不要写这个块。
        ```mistbell-options
        - 玩家会说的第一句
        - 玩家会说的第二句
        ```
        每条以「- 」开头，两条到四条，每条一行。
        """.trimIndent()

    fun parse(text: String): ParsedOptions {
        val openAt = markerAt(text)
        if (openAt < 0) return ParsedOptions(text, emptyList(), attempted = false, parsed = false)
        val choices = choicesOf(text.substring(openAt + OPEN.length))
        return ParsedOptions(
            // 解析失败就原样留着：标记之后的文字可能是正文，不能替模型丢掉。
            prose = if (choices != null) text.substring(0, openAt).trimEnd() else text,
            choices = choices.orEmpty(),
            attempted = true,
            parsed = choices != null,
        )
    }

    /**
     * 流式预览用。块还没写完时 [parse] 一定失败，整段原文会连着半截标记一起显示，
     * 所以预览照旧把最后一个行首标记之后的文字藏起来；落库、显示和抽取都以 [parse] 为准。
     */
    fun preview(text: String): String {
        val openAt = markerAt(text)
        return if (openAt < 0) text else text.substring(0, openAt).trimEnd()
    }

    /**
     * 最后一个自己占一行的标记；正文里顺带提到的标记不算选项块。
     *
     * 界面上要把没解析出来的标记换成说明时用：只有自己占一行的才是选项块的开头。
     */
    fun markerAt(text: String): Int {
        var at = text.lastIndexOf(OPEN)
        while (at >= 0) {
            if (ownsTheLine(text, at)) return at
            at = text.lastIndexOf(OPEN, at - 1)
        }
        return -1
    }

    /**
     * 标记左边得是行首，右边得是行尾、文本末尾，或者紧接着一条选项。
     *
     * 只看左边不够：以「```mistbell-options 是标记示例」开头的行也是行首，
     * 却只是正文里的一句话，按块处理会把它后面的正文全当成选项块：
     * 预览时整段消失，落库时还多记一条作废的选项账本。
     * 同一行紧跟着「- 」的仍算一次尝试：模型把标记和第一条选项写在一行里，
     * 这种失败要留在账本里，不能和正文里顺带提一句混为一谈。
     */
    private fun ownsTheLine(
        text: String,
        at: Int,
    ): Boolean {
        val before = at == 0 || text[at - 1] == '\n'
        val rest = text.substring(at + OPEN.length)
        val lineEnd = rest.isEmpty() || rest[0] == '\n' || rest[0] == '\r'
        val option = rest.trimStart(' ', '\t').startsWith(BULLET)
        return before && (lineEnd || option)
    }

    fun ledger(parsed: ParsedOptions): Ledger {
        val text = parsed.choices.joinToString("\n")
        val decision = if (parsed.parsed) Ledgers.INCLUDED else Ledgers.DROPPED
        val entry =
            LedgerEntry(
                slot = "POST_HISTORY",
                label = "选项",
                kind = "OPTIONS",
                body =
                    LedgerBody(
                        decision = decision,
                        tokens = parsed.choices.size,
                        textHash = Digest.sha256(text),
                        messageId = null,
                        text = text,
                        source = "宿主",
                    ),
            )
        return Ledgers.of(Phase.OPTIONS, Digest.sha256(parsed.prose), listOf(entry))
    }

    /**
     * 已经发生的那一句。
     *
     * 助手原文末尾的选项还没被选中，世界书、抽取和原句召回都不该看见。
     * 玩家发出去的选择是普通消息，原样保留。
     */
    fun spoken(
        role: String,
        text: String,
    ): String = if (role == ASSISTANT) parse(text).prose else text

    /** 抽取提示词里的一行。角色前缀保持原样，正文走 [spoken]。 */
    fun dialogueLine(
        role: String,
        text: String,
    ): String = role + ": " + spoken(role, text)

    private fun choicesOf(rest: String): List<String>? {
        val opened = rest.isNotEmpty() && (rest[0] == '\n' || rest[0] == '\r')
        val lines = if (opened) rest.trimStart('\r', '\n').lines() else emptyList()
        val close = lines.indexOfFirst { it.trim() == CLOSE }
        val tailBlank = close >= 0 && lines.drop(close + 1).joinToString("").isBlank()
        val labels = if (opened && tailBlank) labelsOf(lines.take(close)) else null
        val countOk = labels != null && labels.size in MIN_CHOICES..MAX_CHOICES
        val shapeOk = labels != null && labels.none { it.isEmpty() || it.length > MAX_LABEL }
        val unique = labels != null && labels.distinct().size == labels.size
        return if (countOk && shapeOk && unique) labels else null
    }

    private fun labelsOf(lines: List<String>): List<String>? {
        val labels = mutableListOf<String>()
        for (line in lines) {
            val trimmed = line.trimEnd()
            if (!trimmed.startsWith(BULLET)) return null
            labels += trimmed.removePrefix(BULLET).trim()
        }
        return labels
    }

    private const val ASSISTANT = "assistant"
    private const val CLOSE = "```"
    private const val BULLET = "- "
    private const val MIN_CHOICES = 2
    private const val MAX_CHOICES = 4
    private const val MAX_LABEL = 80
}
