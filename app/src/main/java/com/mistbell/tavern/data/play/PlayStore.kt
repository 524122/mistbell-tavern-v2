package com.mistbell.tavern.data.play

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck

/** 一次要落库的状态。写者记在行上，方便以后对账，不从模型回复里推断。 */
data class CellWrite(
    val conversationId: Long,
    val cell: StateCell,
    val writer: String,
    val reason: String,
    val turnId: Long,
    val updatedAt: Long,
)

data class CheckWrite(
    val conversationId: Long,
    val check: StoredCheck,
    val turnId: Long,
    val createdAt: Long,
)

/**
 * 玩法状态的读写口。
 *
 * 回合外壳和界面都走这里。没有接上库的测试用空实现，装配就当这场还没玩过。
 */
interface PlayStore {
    suspend fun cells(conversationId: Long): List<StateCell>

    suspend fun latestCheck(conversationId: Long): StoredCheck?

    suspend fun saveCell(write: CellWrite)

    suspend fun saveCheck(write: CheckWrite)
}

object EmptyPlayStore : PlayStore {
    override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

    override suspend fun latestCheck(conversationId: Long): StoredCheck? = null

    override suspend fun saveCell(write: CellWrite) = Unit

    override suspend fun saveCheck(write: CheckWrite) = Unit
}
