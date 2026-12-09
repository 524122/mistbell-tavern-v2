package com.mistbell.tavern.capability

/**
 * 这一轮要不要把玩法状态和判定写进提示词。
 *
 * 单元格和判定都空着时，贡献者什么都不交，开和关玩法的装配在其余段上相同。
 */
data class PlayPrompt(
    val cells: List<StateCell> = emptyList(),
    val check: StoredCheck? = null,
)

/** 一次已经结算的判定。正文由规则生成，不从模型回复里抄。 */
data class StoredCheck(
    val roll: Int,
    val difficulty: Int,
    val modifier: Int,
    val success: Boolean,
    val changes: String,
)
