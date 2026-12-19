package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.prompt.PromptRoles

/**
 * 把可见状态、当前场景和这一轮待叙述的判定放进提示词。
 *
 * 调用方用 [PlayPrompt.include] 决定这一轮交不交，也决定状态段还要不要交。
 * 玩法开着但还没写过单元格时，可见键用默认值；故事会话用故事定义的键表与场景名。
 * 只给玩家看的键记一笔未注入，不进消息。模型看不到，也就没法把它写回去。
 * 标了「揭示后注入」的键在偏离默认值之前同样不进消息，进溯源时记未揭示。
 * 多个待叙述判定各自占一段，按路径顺序排列；正文里每个结果句由宿主保证只出现一次。
 */
object StateContributor {
    private const val SOURCE = "玩法状态"
    private const val STATE_KIND = "STATE"
    private const val CHECK_KIND = "CHECK"
    private const val HIDDEN = "只给玩家看"
    private const val UNREVEALED = "尚未揭示"
    private const val EMPTY = "（无）"
    private const val SCENE_PREFIX = "当前场景："

    fun contribute(input: AssemblyInput): List<Contribution> {
        val play = input.play
        if (!play.include) return emptyList()
        val state = stateOf(play)
        val checks =
            play.checks.mapIndexed { index, stored ->
                Contribution(
                    Slot.CHECK,
                    index,
                    Piece("判定", SOURCE, CHECK_KIND, checkText(stored), PromptRoles.SYSTEM),
                )
            }
        return state + checks
    }

    private fun stateOf(play: PlayPrompt): List<Contribution> {
        if (!play.includeState) return emptyList()
        val text = visibleText(play.cells, play.keys, play.scene)
        val visible =
            if (text.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    Contribution(
                        Slot.STATE,
                        0,
                        Piece("当前状态", SOURCE, STATE_KIND, text, PromptRoles.SYSTEM),
                    ),
                )
            }
        return visible + keptOut(play.cells, play.keys)
    }

    /**
     * 结果句由宿主独占：模型只把占位符放在想讲结果的位置，宿主换成规则生成的那一句。
     * 模型漏写时宿主补在正文末尾，所以这里只要告诉它占位符怎么写。
     */
    private fun checkText(stored: StoredCheck): String =
        SkillCheck.prose(stored) +
            "把这次结果讲进回复：在合适的位置原样写上 " + SkillCheck.token(stored) +
            "，宿主会把它换成上面这句结果。不要自己改写掷骰、调整和难度，也不要复述数值。"

    private fun visibleText(
        cells: List<StateCell>,
        keys: List<StateKey>,
        scene: String?,
    ): String {
        val byPath = cells.associateBy { it.path }
        val lines = mutableListOf<String>()
        if (!scene.isNullOrBlank()) lines += SCENE_PREFIX + scene
        keys
            .filter { it.visibility == StateVisibility.MODEL }
            .filter { byPath[it.path]?.retired != true }
            .filter { key -> !key.hiddenUntilRevealed || revealed(key, byPath[key.path]) }
            .forEach { key -> lines += line(key, byPath[key.path]?.value ?: key.defaultValue) }
        return lines.joinToString("\n")
    }

    private fun keptOut(
        cells: List<StateCell>,
        keys: List<StateKey>,
    ): List<Contribution> {
        val byPath = cells.associateBy { it.path }
        return keys
            .filter { it.visibility == StateVisibility.PLAYER }
            .filter { byPath[it.path]?.retired != true }
            .map { key -> hiddenEntry(key, HIDDEN) } +
            keys
                .filter { it.visibility == StateVisibility.MODEL && it.hiddenUntilRevealed }
                .filter { byPath[it.path]?.retired != true }
                .filter { key -> !revealed(key, byPath[key.path]) }
                .map { key -> hiddenEntry(key, UNREVEALED) }
    }

    private fun hiddenEntry(
        key: StateKey,
        note: String,
    ): Contribution {
        return Contribution(
            Slot.STATE,
            0,
            Piece("当前状态", SOURCE, STATE_KIND, line(key, key.defaultValue), PromptRoles.SYSTEM),
            Fate(included = false, dropNote = note, decision = Ledgers.PLAYER_ONLY),
        )
    }

    /** 偏离默认值才算被揭示：例如默认 false 的线索键写成 true 后才进入提示词。 */
    private fun revealed(
        key: StateKey,
        cell: StateCell?,
    ): Boolean = cell != null && cell.value != key.defaultValue

    private fun line(
        key: StateKey,
        value: String,
    ): String {
        val shown = if (value.isEmpty()) EMPTY else value
        return BuiltInPlay.label(key) + " " + shown
    }
}
