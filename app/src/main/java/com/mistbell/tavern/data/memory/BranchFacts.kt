package com.mistbell.tavern.data.memory

/**
 * 事实的来源句在不在活跃路径上。
 *
 * 来源为空的旧事实留着：线性会话的对照清单不能因为补了路径过滤就变掉。
 * 来源明确落在另一条分支上的，装配和对照都不用。
 */
object BranchFacts {
    const val LABEL = "来自另一条分支"

    fun keeps(
        sourceMessageId: Long?,
        activeMessageIds: Set<Long>,
    ): Boolean = sourceMessageId == null || sourceMessageId in activeMessageIds
}
