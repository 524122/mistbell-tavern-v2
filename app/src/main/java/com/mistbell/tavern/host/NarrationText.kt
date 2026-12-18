package com.mistbell.tavern.host

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 把一段正文按多个待叙述判定清洗：占位符换成宿主的结果句，同一条判定的复述只留一遍，
 * 缺句时按判定顺序补在正文末尾。选项标签另行清洗，结果句不能落进玩家要说的话里。
 *
 * 两条判定的结果句可以完全相同。去重和确认都按判定 id 算，不能因为文字相同就并成一条。
 */
internal object NarrationText {
    private const val OPEN = "[[check:"
    private const val CLOSE = "]]"
    private const val FENCE = "```"
    private val TOKEN = Regex("""\[\[check:(\d+)]]""")
    private val TRAILING = Regex("""\[\[[a-z:]*\d*$""")

    fun active(checks: List<StoredCheck>): List<StoredCheck> = checks.filter { it.id > 0L }

    fun renderProse(
        text: String,
        checks: List<StoredCheck>,
        appendMissing: Boolean,
    ): String = Layout(active(checks)).prose(text, appendMissing)

    /**
     * 原文里已经讲到的判定 id。
     *
     * 必须在替换成结果句之前算：替换之后，结果相同的两条判定就分不开了。
     * [appendMissing] 为真时，没写到的句子会补进正文，这些 id 也算讲过。
     */
    fun coveredIds(
        text: String,
        checks: List<StoredCheck>,
        appendMissing: Boolean,
    ): Set<Long> = Layout(active(checks)).covered(text, appendMissing)

    fun cleanChoices(
        choices: List<String>,
        checks: List<StoredCheck>,
    ): List<String> {
        val sentences = checks.map { SkillCheck.prose(it) }
        return choices
            .map { label ->
                var text = TOKEN.replace(label) { "" }
                sentences.forEach { sentence -> text = text.replace(sentence, "") }
                hideIncomplete(text).trim()
            }.filter { it.isNotEmpty() }
            .distinct()
    }

    fun optionsBlock(labels: List<String>): String {
        return StoryOptions.OPEN + "\n" + labels.joinToString("\n") { "- " + it } + "\n" + FENCE
    }

    /** 结尾只有半个占位符的也要藏起来：原样入库就成了没人看得懂的标记。 */
    private fun hideIncomplete(text: String): String {
        val open = text.lastIndexOf(OPEN)
        val cut = if (open >= 0 && !text.substring(open).contains(CLOSE)) open else text.length
        val head = text.substring(0, cut)
        val tail = if (cut < text.length) text.substring(cut + OPEN.length) else ""
        val rest = if (tail.all { it.isDigit() }) "" else tail
        return TRAILING.replace(head + rest, "")
    }

    /**
     * 一次正文里，每个判定 id 最多留下一句。
     *
     * 占位符直接对应 id。抄来的结果句先抵消已经由占位符认领的同文判定，剩下的再按顺序分给还没认领的 id。
     * 多出来的复述删掉。这样只写了 [[check:30]] 时，结果相同的 31 不会被一起确认。
     */
    private class Layout(
        private val checks: List<StoredCheck>,
    ) {
        fun prose(
            text: String,
            appendMissing: Boolean,
        ): String {
            val cleaned = hideIncomplete(text)
            val spans = place(cleaned)
            val kept = spans.filter { it.keep }.map { it.id }.toSet()
            val stitched = stitch(cleaned, spans)
            return if (appendMissing) withMissing(stitched, kept) else stitched
        }

        fun covered(
            text: String,
            appendMissing: Boolean,
        ): Set<Long> {
            val kept = place(hideIncomplete(text)).filter { it.keep }.map { it.id }.toSet()
            return if (appendMissing) checks.map { it.id }.toSet() else kept
        }

        private fun place(text: String): List<Span> {
            val tokens = tokenSpans(text)
            val claimed = tokens.filter { it.keep }.map { it.id }.toMutableSet()
            return (tokens + literalSpans(text, claimed, tokens)).sortedBy { it.start }
        }

        private fun tokenSpans(text: String): List<Span> {
            val known = checks.map { it.id }.toSet()
            val claimed = mutableSetOf<Long>()
            return TOKEN.findAll(text).map { match ->
                val id = match.groupValues[1].toLongOrNull()
                val keep = id != null && id in known && claimed.add(id)
                Span(match.range.first, match.range.last + 1, id ?: 0L, keep)
            }.toList()
        }

        private fun literalSpans(
            text: String,
            claimed: MutableSet<Long>,
            tokens: List<Span>,
        ): List<Span> {
            val spans = mutableListOf<Span>()
            checks.map { SkillCheck.prose(it) }.distinct().forEach { sentence ->
                if (sentence.isNotEmpty()) absorb(text, sentence, claimed, tokens, spans)
            }
            return spans
        }

        private fun absorb(
            text: String,
            sentence: String,
            claimed: MutableSet<Long>,
            tokens: List<Span>,
            spans: MutableList<Span>,
        ) {
            val owners = checks.filter { SkillCheck.prose(it) == sentence }
            val pending = owners.filter { it.id !in claimed }.toMutableList()
            var echoes = owners.count { it.id in claimed }
            occurrences(text, sentence, tokens).forEach { range ->
                spans +=
                    when {
                        echoes > 0 -> {
                            echoes -= 1
                            Span(range.first, range.last + 1, owners.first().id, false)
                        }
                        pending.isNotEmpty() -> {
                            val owner = pending.removeAt(0)
                            claimed += owner.id
                            Span(range.first, range.last + 1, owner.id, true)
                        }
                        else -> Span(range.first, range.last + 1, owners.first().id, false)
                    }
            }
        }

        private fun occurrences(
            text: String,
            sentence: String,
            tokens: List<Span>,
        ): List<IntRange> {
            val found = mutableListOf<IntRange>()
            var from = 0
            while (from < text.length) {
                val at = text.indexOf(sentence, from)
                if (at < 0) break
                val end = at + sentence.length
                val overlaps = tokens.any { span -> at < span.end && end > span.start }
                if (!overlaps) found += at until end
                from = end
            }
            return found
        }

        private fun stitch(
            text: String,
            spans: List<Span>,
        ): String {
            val byId = checks.associateBy { it.id }
            val out = StringBuilder()
            var cursor = 0
            spans.sortedBy { it.start }.forEach { span ->
                if (span.start >= cursor) {
                    out.append(text, cursor, span.start)
                    if (span.keep) out.append(byId[span.id]?.let(SkillCheck::prose).orEmpty())
                    cursor = span.end
                }
            }
            if (cursor < text.length) out.append(text, cursor, text.length)
            return out.toString()
        }

        private fun withMissing(
            prose: String,
            kept: Set<Long>,
        ): String {
            var result = prose
            checks.forEach { check ->
                if (check.id !in kept) {
                    val sentence = SkillCheck.prose(check)
                    result = if (result.isEmpty()) sentence else result + "\n\n" + sentence
                }
            }
            return result
        }
    }

    private class Span(
        val start: Int,
        val end: Int,
        val id: Long,
        val keep: Boolean,
    )
}
