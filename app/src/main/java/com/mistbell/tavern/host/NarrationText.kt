package com.mistbell.tavern.host

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 把一段正文按多个待叙述判定清洗：占位符换成宿主的结果句，抄来的句子只留一遍，
 * 缺句时按判定顺序补在正文末尾。选项标签另行清洗，结果句不能落进玩家要说的话里。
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
    ): String {
        val spoken = checks.filter { text.contains(SkillCheck.prose(it)) }.map { it.id }.toMutableSet()
        var prose =
            TOKEN.replace(text) { match ->
                val id = match.groupValues[1].toLongOrNull()
                val check = checks.firstOrNull { it.id == id }
                if (check != null && spoken.add(check.id)) SkillCheck.prose(check) else ""
            }
        checks.forEach { check ->
            val sentence = SkillCheck.prose(check)
            if (prose.contains(sentence)) prose = once(prose, sentence)
        }
        prose = hideIncomplete(prose)
        return if (appendMissing) appendMissingSentences(prose, checks) else prose
    }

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

    private fun appendMissingSentences(
        proseIn: String,
        checks: List<StoredCheck>,
    ): String {
        var prose = proseIn
        checks.forEach { check ->
            val sentence = SkillCheck.prose(check)
            if (!prose.contains(sentence)) {
                prose = if (prose.isEmpty()) sentence else prose + "\n\n" + sentence
            }
        }
        return prose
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

    /** 同一句出现多遍时只留第一遍。 */
    private fun once(
        text: String,
        sentence: String,
    ): String {
        val first = text.indexOf(sentence)
        if (first < 0) return text
        val head = text.substring(0, first + sentence.length)
        val tail = text.substring(first + sentence.length).replace(sentence, "")
        return head + tail
    }
}
