package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.capability.PlayRow

/**
 * 玩家在聊天里看见的玩法。
 *
 * 场景条件还没有可靠来源，不能从卡名或台词猜这是不是冒险。
 * 所以这里不提供开关，也不提供固定的探路。
 * 已经写下的状态、还没讲完的判定仍然留下：这只决定画不画，不改库里的开关，也不重新结算。
 */
internal data class StorySurface(
    val showSwitch: Boolean,
    val showProbe: Boolean,
    val showConsequences: Boolean,
    val summary: String,
)

internal fun storySurface(
    rows: List<PlayRow>,
    checkPending: Boolean,
    notice: String?,
): StorySurface {
    val summary = PlayCopy.settledSummary(rows)
    val visible = summary.isNotEmpty() || checkPending || !notice.isNullOrBlank()
    return StorySurface(
        showSwitch = false,
        showProbe = false,
        showConsequences = visible,
        summary = summary,
    )
}
