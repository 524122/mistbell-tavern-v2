package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.prompt.PromptRoles

/**
 * 把可见状态和这一轮待叙述的判定放进提示词。
 *
 * 调用方用 [PlayPrompt.include] 决定这一轮交不交，也决定 [PlayPrompt.check] 还要不要讲。
 * 玩法开着但还没写过单元格时，可见键用默认值。
 * 只给玩家看的键记一笔未注入，不进消息。模型看不到，也就没法把它写回去。
 */
object StateContributor {
    private const val SOURCE = "玩法状态"
    private const val STATE_KIND = "STATE"
    private const val CHECK_KIND = "CHECK"
    private const val HIDDEN = "只给玩家看"
    private const val EMPTY = "（无）"

    fun contribute(input: AssemblyInput): List<Contribution> {
        val play = input.play
        if (!play.include) return emptyList()
        val state =
            if (play.includeState) {
                listOf(
                    Contribution(
                        Slot.STATE,
                        0,
                        Piece("当前状态", SOURCE, STATE_KIND, visibleText(play.cells), PromptRoles.SYSTEM),
                    ),
                ) + hidden(play.cells)
            } else {
                emptyList()
            }
        val check =
            play.check?.let { stored ->
                Contribution(
                    Slot.CHECK,
                    0,
                    Piece("判定", SOURCE, CHECK_KIND, checkText(stored), PromptRoles.SYSTEM),
                )
            }
        return state + listOfNotNull(check)
    }

    /**
     * 结果句由宿主独占：模型只把占位符放在想讲结果的位置，宿主换成规则生成的那一句。
     * 模型漏写时宿主补在正文末尾，所以这里只要告诉它占位符怎么写。
     */
    private fun checkText(stored: StoredCheck): String =
        SkillCheck.prose(stored) +
            "把这次结果讲进回复：在合适的位置原样写上 " + SkillCheck.token(stored) +
            "，宿主会把它换成上面这句结果。不要自己改写掷骰、调整和难度，也不要复述数值。"

    private fun visibleText(cells: List<StateCell>): String {
        val byPath = cells.associateBy { it.path }
        return BuiltInPlay.keys
            .filter { it.visibility == StateVisibility.MODEL }
            .filter { byPath[it.path]?.retired != true }
            .joinToString("\n") { key -> line(key, byPath[key.path]?.value ?: key.defaultValue) }
    }

    private fun hidden(cells: List<StateCell>): List<Contribution> {
        val byPath = cells.associateBy { it.path }
        return BuiltInPlay.keys
            .filter { it.visibility == StateVisibility.PLAYER }
            .filter { byPath[it.path]?.retired != true }
            .map { key ->
                val value = byPath[key.path]?.value ?: key.defaultValue
                Contribution(
                    Slot.STATE,
                    0,
                    Piece("当前状态", SOURCE, STATE_KIND, line(key, value), PromptRoles.SYSTEM),
                    Fate(included = false, dropNote = HIDDEN, decision = Ledgers.PLAYER_ONLY),
                )
            }
    }

    private fun line(
        key: StateKey,
        value: String,
    ): String {
        val shown = if (value.isEmpty()) EMPTY else value
        return BuiltInPlay.label(key.path) + " " + shown
    }
}
