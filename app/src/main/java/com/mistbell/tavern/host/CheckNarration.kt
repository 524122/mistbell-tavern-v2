package com.mistbell.tavern.host

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 判定结果句由宿主独占。
 *
 * 提示词里给模型一个占位符，模型把它放在想讲结果的位置；宿主把占位符换成规则生成的结果句。
 * 模型漏写时宿主把结果句补在正文末尾，重复写就合并成一条。
 * 模型自己把结果句原样抄进正文时宿主不再补：提示词已经把整句给了它，抄一遍是最常见的违规。
 * 这样每个判定在回复里正好出现一次：不会被静默丢弃，也不会被模型改写或复述两遍。
 *
 * 选项块不参与叙述：占位符和抄来的原句都只在正文里算，选项按解析结果重写，
 * 结果句永远不会落进玩家要点的选项里。
 */
object CheckNarration {
    /** 落库前的最终正文。 */
    fun settle(
        text: String,
        check: StoredCheck?,
    ): String {
        val stored = check?.takeIf { it.id > 0L } ?: return text
        val parsed = StoryOptions.parse(text)
        // 选项标签里的占位符要去掉：留着会变成一段没人看得懂的标记，
        // 换成结果句又会把判定叙述塞进玩家要说的话里。
        return if (parsed.parsed) {
            narrate(parsed.prose, stored) + "\n" + block(parsed.choices.map { strip(it) })
        } else {
            narrate(text, stored)
        }
    }

    /** 流式预览：写完的占位符先换成结果句，半截占位符先藏起来，不补句。 */
    fun preview(
        text: String,
        check: StoredCheck?,
    ): String {
        val stored = check?.takeIf { it.id > 0L } ?: return text
        return swap(text, stored)
    }

    /**
     * 半截回复落库：和 [preview] 一样不补句，但按选项块拆开，结果句不会落进选项。
     *
     * 半截回复原本不消耗判定；只有结果句已经在这段文字里才算叙述过：
     * 流式预览已经把写完的占位符换成了结果句，玩家读到过，下一轮不能再讲一遍。
     */
    fun partial(
        text: String,
        check: StoredCheck?,
    ): String {
        val stored = check?.takeIf { it.id > 0L } ?: return text
        val parsed = StoryOptions.parse(text)
        return if (parsed.parsed) {
            preview(parsed.prose, stored) + "\n" + block(parsed.choices.map { strip(it) })
        } else {
            preview(text, stored)
        }
    }

    /** 这段文字里有没有这次判定的结果句。落库后据此决定判定算不算叙述过。 */
    fun narrated(
        text: String,
        check: StoredCheck?,
    ): Boolean {
        val stored = check?.takeIf { it.id > 0L } ?: return false
        return text.contains(SkillCheck.prose(stored))
    }

    /** 占位符或抄来的原句只要有一个在，就按「已经讲过一遍」处理；都没有才把结果句补在正文末尾。 */
    private fun narrate(
        prose: String,
        check: StoredCheck,
    ): String {
        val spoken = prose.contains(SkillCheck.prose(check)) || prose.contains(SkillCheck.token(check))
        return if (spoken) {
            swap(prose, check)
        } else {
            StoryOptions.appendToProse(strip(prose), SkillCheck.prose(check))
        }
    }

    /** 第一个占位符换成结果句，其余占位符丢掉；正文里已经有结果句时只留第一遍。 */
    private fun swap(
        text: String,
        check: StoredCheck,
    ): String {
        val sentence = SkillCheck.prose(check)
        val token = SkillCheck.token(check)
        val first = text.indexOf(token)
        return when {
            text.contains(sentence) -> once(strip(text), sentence)
            first < 0 -> strip(text)
            else -> strip(text.substring(0, first)) + sentence + strip(text.substring(first + token.length))
        }
    }

    /** 模型抄了两遍时只留第一遍。 */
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

    /** 去掉所有判定占位符：写错编号的、还没写完的，都不能原样留给玩家。 */
    private fun strip(text: String): String {
        val open = text.lastIndexOf(OPEN)
        val cut = if (open >= 0 && !text.substring(open).contains(CLOSE)) open else text.length
        return TOKEN.replace(text.substring(0, cut), "")
    }

    private fun block(choices: List<String>): String {
        return StoryOptions.OPEN + "\n" + choices.joinToString("\n") { "- " + it } + "\n```"
    }

    private val TOKEN = Regex("""\[\[check:\d+]]""")
    private const val OPEN = "[[check:"
    private const val CLOSE = "]]"
}
