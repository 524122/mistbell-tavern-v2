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
 * 选项写在正文后面的固定块里。解析失败就丢掉选项、只留正文，
 * 避免一块写坏的标记留在界面上。没有这个块的普通回复不算失败。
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
        val openAt = text.lastIndexOf(OPEN)
        if (openAt < 0) return ParsedOptions(text, emptyList(), attempted = false, parsed = false)
        val choices = choicesOf(text.substring(openAt + OPEN.length))
        return ParsedOptions(
            prose = text.substring(0, openAt).trimEnd(),
            choices = choices.orEmpty(),
            attempted = true,
            parsed = choices != null,
        )
    }

    /**
     * 在正文末尾补一段宿主生成的话。
     *
     * 解析成功的选项块要留在最后面：补在它后面会被当成选项块的一部分，这一块就废了。
     */
    fun appendToProse(
        text: String,
        addition: String,
    ): String {
        val openAt = text.lastIndexOf(OPEN)
        val blocked = openAt >= 0 && choicesOf(text.substring(openAt + OPEN.length)) != null
        if (!blocked) return join(text.trimEnd(), addition)
        return join(text.substring(0, openAt).trimEnd(), addition) + "\n" + text.substring(openAt)
    }

    private fun join(
        head: String,
        addition: String,
    ): String = if (head.isEmpty()) addition else head + "\n\n" + addition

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
