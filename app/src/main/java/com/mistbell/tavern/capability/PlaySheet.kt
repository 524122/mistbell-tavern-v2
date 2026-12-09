package com.mistbell.tavern.capability

/** 界面上的一行。隐藏键仍给玩家看，只是不进提示词。 */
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
)

object PlaySheet {
    fun rows(cells: List<StateCell>): List<PlayRow> {
        val byPath = cells.associateBy { it.path }
        return BuiltInPlay.keys.map { key ->
            val cell = byPath[key.path]
            PlayRow(
                path = key.path,
                label = BuiltInPlay.label(key.path),
                value = cell?.value ?: key.defaultValue,
                type = key.type,
                min = key.min,
                max = key.max,
                playerWritable = key.writer == StateWriter.PLAYER && cell?.locked != true && cell?.retired != true,
                hidden = key.visibility == StateVisibility.PLAYER,
                retired = cell?.retired == true,
            )
        }
    }
}
