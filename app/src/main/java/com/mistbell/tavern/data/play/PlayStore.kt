package com.mistbell.tavern.data.play

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.capability.scene.SceneState
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionResult.Rejected
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StoryBinding

/** 一次要落库的状态。写者记在行上，方便以后对账，不从模型回复里推断。 */
data class CellWrite(
    val conversationId: Long,
    val cell: StateCell,
    val writer: String,
    val reason: String,
    val turnId: Long,
    val updatedAt: Long,
    /** 为空时由仓库锚定到当前活跃叶；行动结算可显式给出行动消息 id。 */
    val anchorMessageId: Long? = null,
)

data class CheckWrite(
    val conversationId: Long,
    val check: StoredCheck,
    val turnId: Long,
    val createdAt: Long,
    /** 为空时由仓库锚定到当前活跃叶。 */
    val anchorMessageId: Long? = null,
)

/** 行动结算留下的记录：actionId 与结果句按行动消息锚定，换文案也不影响旧记录回放。 */
data class ActionWrite(
    val conversationId: Long,
    val actionId: String,
    val label: String,
    val settlementId: Long,
    val sentence: String?,
    val createdAt: Long,
    val anchorMessageId: Long,
)

/**
 * 玩法状态的读写口。
 *
 * 回合外壳和界面都走这里。没有接上库的测试用空实现，装配就当这场还没玩过。
 * 事件按锚点挂在消息树上，读取时沿活跃路径折叠；界面看 [latestCheck]，提示词看 [pendingChecks]，
 * 两者来自同一份折叠，不再合成一次查询。
 */
interface PlayStore {
    /**
     * 把一次结算里的读取和写入包在一起。
     *
     * 失败时必须撤回这次的全部写入：状态事件、判定与确认要么一起落下，要么一起不落。
     */
    suspend fun <T> transact(block: suspend PlayStore.() -> T): T

    suspend fun cells(conversationId: Long): List<StateCell>

    /** 界面上的上次结果。叙述过之后也留着，给玩家看。 */
    suspend fun latestCheck(conversationId: Long): StoredCheck?

    /** 活跃路径上还没被叙述确认的判定，按路径顺序。可能不止一条。 */
    suspend fun pendingChecks(conversationId: Long): List<StoredCheck>

    suspend fun saveCell(write: CellWrite)

    /** 写入一次判定并返回分配到的行 id。 */
    suspend fun saveCheck(write: CheckWrite): Long

    /**
     * 把 [checkIds] 标记为在助手消息 [assistantMessageId] 里叙述过了。
     *
     * 确认挂在那一助手消息上：同一行动的另一片回复叶没有这条确认，仍会重讲同一个结果。
     */
    suspend fun acknowledgeNarration(
        conversationId: Long,
        checkIds: List<Long>,
        assistantMessageId: Long,
        now: Long,
    )

    /** 一次读取：场景、状态、判定用同一份路径折叠。假存储可以只实现分项方法。 */
    suspend fun read(conversationId: Long): PlaySnapshot =
        PlaySnapshot(
            cells = cells(conversationId),
            latestCheck = latestCheck(conversationId),
            pendingChecks = pendingChecks(conversationId),
        )

    /** 显式绑定一个内置故事。绑定只写一次，不覆盖已有绑定。 */
    suspend fun bindStory(
        conversationId: Long,
        binding: StoryBinding,
        now: Long,
    ) = Unit

    /** 由宿主确认并落一次场景转换。模型、卡字段与自由输入都不能走到这里。 */
    suspend fun transition(write: SceneTransitionWrite): SceneTransitionResult = Rejected(NOT_SUPPORTED)

    private companion object {
        const val NOT_SUPPORTED = "这个存储不支持场景转换"
    }
}

/** 最近一条还没叙述的判定。只给只需要一句提示的调用方用。 */
suspend fun PlayStore.pendingCheck(conversationId: Long): StoredCheck? = pendingChecks(conversationId).lastOrNull()

/** 当前场景。没有绑定故事或条件冲突时按 [SceneState] 的约定返回空场景。 */
suspend fun PlayStore.scene(conversationId: Long): SceneState = read(conversationId).scene

object EmptyPlayStore : PlayStore {
    override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

    override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

    override suspend fun latestCheck(conversationId: Long): StoredCheck? = null

    override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = emptyList()

    override suspend fun saveCell(write: CellWrite) = Unit

    override suspend fun saveCheck(write: CheckWrite): Long = 0L

    override suspend fun acknowledgeNarration(
        conversationId: Long,
        checkIds: List<Long>,
        assistantMessageId: Long,
        now: Long,
    ) = Unit

    override suspend fun read(conversationId: Long): PlaySnapshot = PlaySnapshot()
}
