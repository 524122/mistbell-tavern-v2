package com.mistbell.tavern.capability

/**
 * 界面上的一行。隐藏键仍给玩家看，只是不进提示词。
 *
 * [settled] 为假表示库里还没有这一格，[value] 是默认值。
 * 已经写下的 0 是当前值，不是没改过的默认 80。
 * [keys] 由调用方给：故事会话用故事定义的键表，旧会话用内置表。
 */
data class PlayRow(
    val path: String,
    val label: String,
    val value: String,
    val type: StateType,
    val min: Long?,
    val max: Long?,
    val playerWritable: Boolean,
    val hidden: Boolean,
    val retired: Boolean,
    val settled: Boolean,
    val ruleOwned: Boolean,
    val members: List<String> = emptyList(),
)

object PlaySheet {
    fun rows(
        cells: List<StateCell>,
        keys: List<StateKey> = BuiltInPlay.keys,
    ): List<PlayRow> {
        val byPath = cells.associateBy { it.path }
        return keys.map { key ->
            val cell = byPath[key.path]
            PlayRow(
                path = key.path,
                label = BuiltInPlay.label(key),
                value = cell?.value ?: key.defaultValue,
                type = key.type,
                min = key.min,
                max = key.max,
                playerWritable = key.writer == StateWriter.PLAYER && cell?.locked != true && cell?.retired != true,
                hidden =
                    key.visibility == StateVisibility.PLAYER ||
                        (key.hiddenUntilRevealed && (cell == null || cell.value == key.defaultValue)),
                retired = cell?.retired == true,
                // 没有单元格时仍显示默认值，但 settled 为假，界面才能说出「还没改过」。
                settled = cell != null,
                ruleOwned = key.writer == StateWriter.RULE,
                members = key.members,
            )
        }
    }
}
