package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.capability.PlayRow

/**
 * 玩家在聊天里看见的玩法。
 *
 * 场景名只在宿主绑定的故事解析出当前场景时出现；冲突或普通卡不显示，也不补默认属性。
 * 没有场景时不提供开关，也不提供固定的探路。已经写下的状态、还没讲完的判定仍然留下：
 * 这只决定画不画，不改库里的开关，也不重新结算。
 */
internal data class StorySurface(
    val showSwitch: Boolean,
    val showProbe: Boolean,
    val showConsequences: Boolean,
    val summary: String,
    val sceneLabel: String? = null,
)

internal fun storySurface(
    rows: List<PlayRow>,
    checkPending: Boolean,
    notice: String?,
    sceneLabel: String? = null,
): StorySurface {
    val summary = PlayCopy.settledSummary(rows)
    val visible = summary.isNotEmpty() || checkPending || !notice.isNullOrBlank() || !sceneLabel.isNullOrBlank()
    return StorySurface(
        showSwitch = false,
        showProbe = false,
        showConsequences = visible,
        summary = summary,
        sceneLabel = sceneLabel,
    )
}
