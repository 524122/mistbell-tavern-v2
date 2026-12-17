package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.story.StoryOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 结果句由宿主独占：占位符换成规则生成的那一句，漏写补在正文末尾，重复合并成一条。 */
class CheckNarrationTest {
    @Test
    fun placeholderBecomesTheRuleSentence() {
        val settled = CheckNarration.settle("你推开门。" + token(), check())

        assertEquals("你推开门。" + sentence(), settled)
        assertFalse(settled.contains("[[check:"))
    }

    @Test
    fun missingPlaceholderIsAppendedToTheProse() {
        val settled = CheckNarration.settle("你推开门。", check())

        assertEquals("你推开门。\n\n" + sentence(), settled)
    }

    @Test
    fun appendedSentenceStaysBeforeTheOptionsBlock() {
        val block = StoryOptions.OPEN + "\n- 进去\n- 离开\n```"
        val settled = CheckNarration.settle("你推开门。\n" + block, check())
        val parsed = StoryOptions.parse(settled)

        assertTrue(parsed.parsed)
        assertEquals(listOf("进去", "离开"), parsed.choices)
        assertTrue(parsed.prose.endsWith(sentence()))
    }

    @Test
    fun repeatedPlaceholderCollapsesToOne() {
        val settled = CheckNarration.settle("你推开门。" + token() + "然后呢？" + token(), check())

        assertEquals("你推开门。" + sentence() + "然后呢？", settled)
    }

    @Test
    fun sentenceCopiedByTheModelIsNotAppendedAgain() {
        val copied = "（这一轮检定的判定：" + sentence() + "。）"

        assertEquals(copied, CheckNarration.settle(copied, check()))
        assertEquals("你推开门。" + sentence(), CheckNarration.settle("你推开门。" + token() + sentence(), check()))
    }

    @Test
    fun placeholderInsideAnOptionStaysOutOfTheChoices() {
        val reply = "你推开门。\n" + StoryOptions.OPEN + "\n- 进去\n- 离开" + token() + "\n```"
        val settled = CheckNarration.settle(reply, check())
        val parsed = StoryOptions.parse(settled)

        assertTrue(parsed.parsed)
        assertEquals(listOf("进去", "离开"), parsed.choices)
        assertTrue(parsed.prose.endsWith(sentence()))
        assertFalse(settled.contains("[[check:"))
    }

    @Test
    fun sentenceCopiedTwiceIsKeptOnce() {
        val copied = sentence() + "他又说了一遍：" + sentence()

        assertEquals(sentence() + "他又说了一遍：", CheckNarration.settle(copied, check()))
    }

    @Test
    fun wrongIdTokenIsDroppedAndTheProseStays() {
        val reply = "你推开门。[[check:99]]然后呢？"

        assertEquals("你推开门。然后呢？", CheckNarration.preview(reply, check()))
        assertEquals("你推开门。然后呢？\n\n" + sentence(), CheckNarration.settle(reply, check()))
    }

    @Test
    fun previewWithACopiedSentenceAndAPlaceholderShowsOne() {
        val preview = CheckNarration.preview("你推开门。" + sentence() + token(), check())

        assertEquals("你推开门。" + sentence(), preview)
    }

    @Test
    fun partialKeepsAFinishedPlaceholderAsTheSentence() {
        assertEquals("你推开门。" + sentence(), CheckNarration.partial("你推开门。" + token(), check()))
        assertEquals("你推开门。", CheckNarration.partial("你推开门。[[check:1", check()))
        assertTrue(CheckNarration.narrated("你推开门。" + sentence(), check()))
        assertFalse(CheckNarration.narrated("你推开门。", check()))
    }

    @Test
    fun halfWrittenPlaceholderIsHiddenInPreview() {
        val preview = CheckNarration.preview("你推开门。[[check:1", check())

        assertEquals("你推开门。", preview)
    }

    @Test
    fun noCheckLeavesTheTextAlone() {
        assertEquals("你推开门。", CheckNarration.settle("你推开门。", null))
        assertEquals("你推开门。", CheckNarration.preview("你推开门。", null))
        assertEquals("你推开门。", CheckNarration.settle("你推开门。", check().copy(id = 0L)))
    }

    /** 结果句只写在选项里：正文要补一句，选项里那一句不能留着。 */
    @Test
    fun aSentenceCopiedIntoAnOptionIsNotKeptInTheChoice() {
        val reply = "你推开门。\n" + StoryOptions.OPEN + "\n- " + sentence() + "\n- 离开\n" + FENCE
        val settled = CheckNarration.settle(reply, check())

        assertFalse(settled.contains(StoryOptions.OPEN))
        assertEquals(1, Regex(Regex.escape(sentence())).findAll(settled).count())
    }

    /** 中断时结果句只在选项里：正文没讲过，判定不能算叙述过。 */
    @Test
    fun aSentenceOnlyInAnOptionDoesNotNarrateTheCheck() {
        val reply = "你推开门。\n" + StoryOptions.OPEN + "\n- " + sentence() + "\n- 离开\n" + FENCE
        val partial = CheckNarration.partial(reply, check())

        assertFalse(CheckNarration.narrated(partial, check()))
    }

    /** 正文有占位符、选项抄了原句：预览里的正文要保住结果句。 */
    @Test
    fun aCopiedSentenceInAnOptionDoesNotEmptyTheProsePlaceholder() {
        val reply = "你推开门。" + token() + "\n" + StoryOptions.OPEN + "\n- " + sentence() + "\n- 离开\n" + FENCE
        val preview = CheckNarration.preview(reply, check())

        assertTrue(preview.contains(sentence()))
    }

    /** 清洗后重名的选项不能写成块：解析会失败，整块会被当成正文留在消息里。 */
    @Test
    fun duplicateLabelsAfterCleaningDoNotProduceABlock() {
        val reply = "你推开门。\n" + StoryOptions.OPEN + "\n- 进去" + token() + "\n- 进去\n" + FENCE
        val settled = CheckNarration.settle(reply, check())

        assertFalse(settled.contains(StoryOptions.OPEN))
        assertTrue(settled.endsWith(sentence()))
    }

    /** 占位符只写了一半（连冒号都还没有）：预览和落库都要藏起来。 */
    @Test
    fun aHalfWrittenTokenWithoutTheColonIsHidden() {
        assertEquals("你推开门。", CheckNarration.preview("你推开门。[[chec", check()))
        assertEquals("你推开门。", CheckNarration.partial("你推开门。[[chec", check()))
    }

    /** 模型写了标记却把结果句直接写在后面：结果句不能被清洗掉。 */
    @Test
    fun aSentenceAfterAnUnfinishedTokenIsKept() {
        val reply = "门开了。[[check:" + sentence()
        val settled = CheckNarration.settle(reply, check())

        assertTrue(settled.contains(sentence()))
        assertTrue(CheckNarration.narrated(settled, check()))
    }

    @Test
    fun twoChecksAreEachNarratedExactlyOnce() {
        val first = check(id = 1L, changes = "体力 80 改为 75。")
        val second = check(id = 2L, changes = "线索已记下。")
        val text = "第一段" + SkillCheck.token(first) + "第二段" + SkillCheck.token(second)
        val settled = CheckNarration.settle(text, listOf(first, second))

        assertFalse(settled.contains("[[check:"))
        assertEquals(1, Regex(Regex.escape(SkillCheck.prose(first))).findAll(settled).count())
        assertEquals(1, Regex(Regex.escape(SkillCheck.prose(second))).findAll(settled).count())
        assertTrue(CheckNarration.narrated(settled, first))
        assertTrue(CheckNarration.narrated(settled, second))
    }

    @Test
    fun missingSecondSentenceIsAppendedInOrderAndCountsAsNarrated() {
        val first = check(id = 1L, changes = "体力 80 改为 75。")
        val second = check(id = 2L, changes = "线索已记下。")
        val settled = CheckNarration.settle("门开了。" + SkillCheck.token(first), listOf(first, second))

        assertTrue(settled.endsWith(SkillCheck.prose(first) + "\n\n" + SkillCheck.prose(second)))
        assertTrue(CheckNarration.narrated(settled, second))
    }

    @Test
    fun previewWithTwoChecksLeavesUnfinishedPlaceholdersHidden() {
        val first = check(id = 1L, changes = "体力 80 改为 75。")
        val second = check(id = 2L, changes = "线索已记下。")
        val preview = CheckNarration.preview("门开了。" + SkillCheck.token(first) + "[[check:2", listOf(first, second))

        assertEquals("门开了。" + SkillCheck.prose(first), preview)
    }

    private fun token(): String = SkillCheck.token(check())

    private fun sentence(): String = SkillCheck.prose(check())

    private fun check(
        id: Long = ID,
        changes: String = CHANGES,
    ): StoredCheck =
        StoredCheck(
            roll = ROLL,
            difficulty = BuiltInPlay.DIFFICULTY,
            modifier = MODIFIER,
            success = false,
            changes = changes,
            id = id,
            pendingPrompt = true,
        )

    private companion object {
        const val FENCE = "```"
        const val ID = 12L
        const val ROLL = 4
        const val MODIFIER = 8
        const val CHANGES = "体力 80 改为 70。"
    }
}
