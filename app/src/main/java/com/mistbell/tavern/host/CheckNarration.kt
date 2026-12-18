package com.mistbell.tavern.host

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 判定结果句由宿主独占。一轮可以有多条待叙述判定，按路径顺序处理。
 *
 * 提示词里给模型一个占位符，模型把它放在想讲结果的位置；宿主把占位符换成规则生成的那一句。
 * 模型漏写时宿主把结果句补在正文末尾，重复写就合并成一条。
 * 模型自己把结果句原样抄进正文时宿主不再补：提示词已经把整句给了它，抄一遍是最常见的违规。
 * 这样每个判定在回复里正好出现一次：不会被静默丢弃，也不会被模型改写或复述两遍。
 *
 * 选项块不参与叙述：占位符和抄来的原句都只在正文里算，选项按解析结果重写，
 * 结果句永远不会落进玩家要点的选项里。判定算不算讲过，也只看正文。
 */
object CheckNarration {
    /** 落库前的最终正文。 */
    fun settle(
        text: String,
        check: StoredCheck?,
    ): String = settle(text, listOfNotNull(check))

    fun settle(
        text: String,
        checks: List<StoredCheck>,
    ): String {
        val active = NarrationText.active(checks)
        if (active.isEmpty()) return text
        val parsed = StoryOptions.parse(text)
        return if (parsed.parsed) {
            withChoices(NarrationText.renderProse(parsed.prose, active, appendMissing = true), parsed.choices, active)
        } else {
            NarrationText.renderProse(text, active, appendMissing = true)
        }
    }

    /** 流式预览：写完的占位符先换成结果句，半截占位符先藏起来，不补句。 */
    fun preview(
        text: String,
        check: StoredCheck?,
    ): String = preview(text, listOfNotNull(check))

    fun preview(
        text: String,
        checks: List<StoredCheck>,
    ): String {
        val active = NarrationText.active(checks)
        if (active.isEmpty()) return text
        val parsed = StoryOptions.parse(text)
        return if (parsed.parsed) {
            withChoices(NarrationText.renderProse(parsed.prose, active, appendMissing = false), parsed.choices, active)
        } else {
            NarrationText.renderProse(text, active, appendMissing = false)
        }
    }

    /**
     * 半截回复落库：和 [preview] 一样不补句，但按选项块拆开，结果句不会落进选项。
     *
     * 半截回复原本不消耗判定；只有结果句已经在这段文字的正文里才算叙述过：
     * 流式预览已经把写完的占位符换成了结果句，玩家读到过，下一轮不能再讲一遍。
     */
    fun partial(
        text: String,
        check: StoredCheck?,
    ): String = preview(text, check)

    fun partial(
        text: String,
        checks: List<StoredCheck>,
    ): String = preview(text, checks)

    /**
     * 原文里哪些判定已经被讲到。确认走这里，不走替换后的正文。
     *
     * 占位符带判定 id。抄来的结果句按 id 对上，同一句出现一次只算一条。
     * 两条结果完全相同的判定，不能因为替换后的文字一样就互相确认。
     * [appendMissing] 为真时，宿主会把没写到的结果句补进正文，这些判定也算讲过。
     */
    fun coveredIds(
        text: String,
        checks: List<StoredCheck>,
        appendMissing: Boolean,
    ): Set<Long> {
        val active = NarrationText.active(checks)
        val parsed = StoryOptions.parse(text)
        val prose = if (parsed.parsed) parsed.prose else text
        return NarrationText.coveredIds(prose, active, appendMissing)
    }

    /** 这段文字的正文里有没有这次判定的结果句。单条判定的落库检查用；多条相同结果要用 [coveredIds]。 */
    fun narrated(
        text: String,
        check: StoredCheck?,
    ): Boolean {
        val stored = check?.takeIf { it.id > 0L } ?: return false
        val parsed = StoryOptions.parse(text)
        // 只看正文：结果句落在选项里不算讲过，玩家要点的那句话里不该有判定叙述。
        val prose = if (parsed.parsed) parsed.prose else text
        return prose.contains(SkillCheck.prose(stored))
    }

    /**
     * 选项块按清洗后的标签重写。
     *
     * 标签里的占位符和结果句都要去掉：那是宿主独占的内容，不能落进玩家要点的话里。
     * 清洗后不足两条就不写块：重写出来的块要是同名或空标签，解析会失败，
     * 整块会被当成正文留在消息里。
     */
    private fun withChoices(
        prose: String,
        choices: List<String>,
        checks: List<StoredCheck>,
    ): String {
        val labels = NarrationText.cleanChoices(choices, checks)
        if (labels.size < MIN_CHOICES) return prose
        return prose + "\n" + NarrationText.optionsBlock(labels)
    }

    private const val MIN_CHOICES = 2
}
