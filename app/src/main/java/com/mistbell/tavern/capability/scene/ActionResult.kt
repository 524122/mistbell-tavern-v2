package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateWriter
import com.mistbell.tavern.capability.StoredCheck

/** 一次结算里某个状态键的前后值。写者固定是规则，记录和界面都看这份。 */
data class StateChange(
    val path: String,
    val before: String,
    val after: String,
    val writer: StateWriter = StateWriter.RULE,
)

/**
 * 一次行动结算的结果。
 *
 * settlementId 就是行动消息 id；check 为空表示这一步没有随机判定。
 * sentence 是宿主生成的结果句；没有检定时为空，正文由模型叙述。
 */
data class ActionResult(
    val settlementId: Long,
    val actionId: String,
    val sceneBefore: String?,
    val sceneAfter: String?,
    val check: StoredCheck?,
    val changes: List<StateChange>,
    val reveals: List<String>,
    val sentence: String?,
)
