package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.PlayRow

/**
 * 玩法条要画的东西。收成一个参数，避免 [PlayHud] 的参数个数越过检查。
 */
data class PlayHudState(
    val rows: List<PlayRow> = emptyList(),
    val checkText: String? = null,
    val notice: String? = null,
    val checkPending: Boolean = false,
    val enabled: Boolean = true,
)
