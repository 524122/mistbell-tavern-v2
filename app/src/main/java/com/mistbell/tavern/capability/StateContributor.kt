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
        val visible =
            Contribution(
                Slot.STATE,
                0,
                Piece("当前状态", SOURCE, STATE_KIND, visibleText(play.cells), PromptRoles.SYSTEM),
            )
        val check =
            play.check?.let { stored ->
                Contribution(
                    Slot.CHECK,
                    0,
                    Piece("判定", SOURCE, CHECK_KIND, SkillCheck.prose(stored), PromptRoles.SYSTEM),
                )
            }
        return listOfNotNull(visible, check) + hidden(play.cells)
    }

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
        // 模型和玩家看到同一套词：提示词里写「从容」，不是 calm。
        // 库存里仍存英文原值，模型写状态也不走这条路（状态只能由规则或玩家写）。
        val shown = if (value.isEmpty()) EMPTY else PlayCopy.shown(value)
        return BuiltInPlay.label(key.path) + " " + shown
    }
}
