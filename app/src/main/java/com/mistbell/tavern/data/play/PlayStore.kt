package com.mistbell.tavern.data.play

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck

/**
 * 一次要落库的状态。写者记在行上，方便以后对账，不从模型回复里推断。
 *
 * turnId 是这次结算的事件 ID：同一次结算写下的单元格和判定共用一个值。
 */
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
 * 界面看 [latestCheck]，提示词只看 [pendingCheck]，两者不要合成一次查询。
 */
interface PlayStore {
    /**
     * 把一次结算里的读取和写入包在一起。
     *
     * 失败时必须撤回这次的全部写入。单元格是先删后插，删完还没插入就中断的话，旧值会丢。
     */
    suspend fun <T> transact(block: suspend PlayStore.() -> T): T

    suspend fun cells(conversationId: Long): List<StateCell>

    /** 界面上的上次结果。叙述过之后也留着，给玩家看。 */
    suspend fun latestCheck(conversationId: Long): StoredCheck?

    /** 还没被成功落库的那一轮叙述过的判定。没有就空，提示词不重复旧结果。 */
    suspend fun pendingCheck(conversationId: Long): StoredCheck?

    suspend fun saveCell(write: CellWrite)

    suspend fun saveCheck(write: CheckWrite)

    /**
     * 这场会话里已经用过的最大事件 ID，没有记录就是 0。
     *
     * 事件 ID 既是随机种子也是每一行的 turnId。界面是每次进来新建的，
     * 只靠内存里的「上一个 +1」不够：时钟回拨或同一毫秒会把旧值再用一遍。
     */
    suspend fun latestTurnId(conversationId: Long): Long

    /**
     * 这一轮已经把 [checkId] 和更早的待叙述判定写进提示词，并且回复落库了。
     *
     * 比它新的判定留着。装配之后才发生的检定，不能被这一轮清掉。
     */
    suspend fun acknowledgePrompt(
        conversationId: Long,
        checkId: Long,
    )
}

object EmptyPlayStore : PlayStore {
    override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

    override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

    override suspend fun latestCheck(conversationId: Long): StoredCheck? = null

    override suspend fun pendingCheck(conversationId: Long): StoredCheck? = null

    override suspend fun saveCell(write: CellWrite) = Unit

    override suspend fun saveCheck(write: CheckWrite) = Unit

    override suspend fun latestTurnId(conversationId: Long): Long = 0L

    override suspend fun acknowledgePrompt(
        conversationId: Long,
        checkId: Long,
    ) = Unit
}
