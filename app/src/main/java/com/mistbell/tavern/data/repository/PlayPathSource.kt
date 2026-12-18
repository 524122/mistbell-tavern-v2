package com.mistbell.tavern.data.repository

/**
 * 玩法折叠需要的路径来源。
 *
 * 活跃路径按根到活跃叶排列；活跃叶为空表示会话还没有消息，新事件锚定在根上。
 * 真实实现是 [ChatRepository]；纯 JVM 测试用替换路径的假实现验证分支隔离。
 */
interface PlayPathSource {
    /**
     * 根到叶的消息 id。空列表是还没有消息的合法会话。
     * null 表示路径损坏或无法确定，折叠不能把它当成初始场景。
     */
    suspend fun activePathIds(conversationId: Long): List<Long>?

    suspend fun activeLeafId(conversationId: Long): Long?
}
