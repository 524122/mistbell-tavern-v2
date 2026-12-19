package com.mistbell.tavern.capability

/** 路径上的一次玩法事实属于哪一类。 */
enum class PlayRecordKind {
    /** 状态被写了一次。 */
    CELL,

    /** 一次判定。 */
    CHECK,

    /** 场景切换。 */
    SCENE,

    /** 一次规则行动。 */
    ACTION,
}

/**
 * 活跃路径上的一次玩法事实。
 *
 * 经历、状态变化与判定历史读的是这一份：只包含当前路径上的事实，
 * 换到另一条分支后，那条路径的行动与状态变化不会出现。
 */
data class PlayRecord(
    val kind: PlayRecordKind,
    /** 状态键路径、行动 id 或切换前的场景 id。 */
    val path: String = "",
    /** 新值、结果句或切换后的场景 id。 */
    val value: String = "",
    val writer: String = "",
    /** 这次写入或这次结算的原因：行动 id 或判定名。 */
    val reason: String = "",
    val check: StoredCheck? = null,
)
