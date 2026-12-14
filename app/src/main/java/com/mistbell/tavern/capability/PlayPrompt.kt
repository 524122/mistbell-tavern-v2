package com.mistbell.tavern.capability

/**
 * 这一轮要不要把玩法状态和判定写进提示词。
 *
 * [check] 只放还没叙述过的那一次。界面上的上次结果另查，不从这里读。
 * [include] 为假时，即使格子或判定还在，贡献者也什么都不交。
 * 缺省时，格子和判定都空着就不交，开着玩法但还没写过格子时由调用方显式打开。
 */
data class PlayPrompt(
    val cells: List<StateCell> = emptyList(),
    val check: StoredCheck? = null,
    val include: Boolean = cells.isNotEmpty() || check != null,
    /** 为假时不交状态格。关掉玩法后只补讲已经落下的判定时用，避免空格子被写成默认体力。 */
    val includeState: Boolean = true,
)

/**
 * 一次已经结算的判定。正文由规则生成，不从模型回复里抄。
 *
 * [id] 为 0 表示还没落库。[pendingPrompt] 为真时，下一轮成功落库前可以注入一次。
 */
data class StoredCheck(
    val roll: Int,
    val difficulty: Int,
    val modifier: Int,
    val success: Boolean,
    val changes: String,
    val id: Long = 0,
    val pendingPrompt: Boolean = false,
)
