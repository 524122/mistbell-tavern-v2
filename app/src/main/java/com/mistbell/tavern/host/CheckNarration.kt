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
 */
object CheckNarration {
    /** 落库前的最终正文。 */
    fun settle(
        text: String,
        check: StoredCheck?,
    ): String {
        val stored = check?.takeIf { it.id > 0L } ?: return text
        val token = SkillCheck.token(stored)
        val sentence = SkillCheck.prose(stored)
        // 正文里已经有这一句时不能再补：补了同一次判定就出现两次。
        // 这时占位符也一并丢掉，否则替换之后还是两句。
        return if (text.contains(sentence)) {
            text.replace(token, "")
        } else if (text.contains(token)) {
            collapse(text, token, sentence)
        } else {
            StoryOptions.appendToProse(text, sentence)
        }
    }

    /** 流式预览：写完的占位符先换成结果句，半截占位符先藏起来。 */
    fun preview(
        text: String,
        check: StoredCheck?,
    ): String {
        val stored = check?.takeIf { it.id > 0L } ?: return text
        val token = SkillCheck.token(stored)
        val open = text.lastIndexOf(OPEN)
        val shown = if (open >= 0 && text.indexOf(token, open) < 0) text.substring(0, open) else text
        return collapse(shown, token, SkillCheck.prose(stored))
    }

    /** 第一个占位符换成结果句，其余的丢掉。 */
    private fun collapse(
        text: String,
        token: String,
        sentence: String,
    ): String {
        val first = text.indexOf(token)
        if (first < 0) return text
        return text.substring(0, first) + sentence + text.substring(first + token.length).replace(token, "")
    }

    private const val OPEN = "[[check:"
}
