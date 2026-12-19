package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.PlayFold
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StoryBinding
import com.mistbell.tavern.capability.scene.StoryCatalog
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore

/**
 * 玩法表的读写。单元格、判定、确认、场景转换与行动记录都是带锚点的追加事件，
 * 读取时沿活跃路径折叠。
 *
 * 旧行锚点为空，表示会话根，对整条会话生效；新事件锚定在写下去时的活跃叶，
 * 或由行动结算显式给出行动消息 id。写入必须放在 [transactions] 里。
 * 最近一次判定留给界面；[pendingChecks] 才是路径上还没叙述的全部判定。
 * 快照同时带当前定义、活跃叶与路径事件修订号，行动令牌靠后两者判断过期。
 */
class PlayRepository(
    private val dao: PlayDao,
    private val paths: PlayPathSource,
    private val transactions: TransactionRunner,
    private val stories: StoryCatalog,
) : PlayStore {
    override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
        val store = this
        return transactions { store.block() }
    }

    override suspend fun read(conversationId: Long): PlaySnapshot {
        val rows = dao.list(conversationId)
        val stored = dao.storyBinding(conversationId)?.toBinding()
        val definition = stored?.let(stories::find)
        val events = rows.mapNotNull { it.toPlayEvent() }
        val path = paths.activePathIds(conversationId)
        val folded =
            if (path == null) {
                PlayFold.foldRootOnly(events)
            } else {
                PlayFold.fold(definition, events, path)
            }
        return PlaySnapshot(
            scene = sceneOf(stored, definition, folded),
            cells = folded.cells,
            latestCheck = folded.latestCheck,
            pendingChecks = folded.pendingChecks,
            definition = definition,
            activeLeafId = paths.activeLeafId(conversationId),
            revision = folded.revision,
            records = orderedByPath(rows, path).mapNotNull { it.toPlayRecord() },
        )
    }

    override suspend fun cells(conversationId: Long): List<StateCell> = read(conversationId).cells

    override suspend fun latestCheck(conversationId: Long): StoredCheck? = read(conversationId).latestCheck

    override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = read(conversationId).pendingChecks

    override suspend fun bindStory(
        conversationId: Long,
        binding: StoryBinding,
        now: Long,
    ) {
        dao.bindStory(
            StoryBindingEntity(
                conversationId = conversationId,
                storyId = binding.storyId,
                storyVersion = binding.version,
                storyDigest = binding.digest,
                createdAt = now,
            ),
        )
    }

    override suspend fun saveCell(write: CellWrite) {
        val anchor = write.anchorMessageId ?: paths.activeLeafId(write.conversationId)
        dao.insert(write.toPlayEntry(anchor))
    }

    override suspend fun saveCheck(write: CheckWrite): Long {
        val anchor = write.anchorMessageId ?: paths.activeLeafId(write.conversationId)
        return dao.insert(write.toPlayEntry(anchor))
    }

    override suspend fun acknowledgeNarration(
        conversationId: Long,
        checkIds: List<Long>,
        assistantMessageId: Long,
        now: Long,
    ) {
        if (checkIds.isEmpty() || assistantMessageId <= 0L) return
        val existing =
            dao
                .list(conversationId)
                .filter { it.kind == KIND_ACK && it.anchorMessageId == assistantMessageId }
                .map { it.path }
                .toSet()
        checkIds
            .distinct()
            .filter { it > 0L && it.toString() !in existing }
            .forEach { checkId -> dao.insert(ackEntry(conversationId, checkId, assistantMessageId, now)) }
    }

    override suspend fun transition(write: SceneTransitionWrite): SceneTransitionResult {
        return transactions {
            val stored = dao.storyBinding(write.conversationId)?.toBinding()
            val definition = stored?.let(stories::find)
            val path = paths.activePathIds(write.conversationId)
            if (path == null) {
                return@transactions SceneTransitionResult.Rejected(PlayFold.CONFLICT_PATH)
            }
            val folded =
                definition?.let { story ->
                    PlayFold.fold(story, dao.list(write.conversationId).mapNotNull { it.toPlayEvent() }, path)
                }
            when (val plan = planTransition(write, stored, definition, folded, path)) {
                is TransitionPlan.Blocked -> SceneTransitionResult.Rejected(plan.reason)
                is TransitionPlan.Move -> {
                    val anchor = plan.anchorMessageId ?: paths.activeLeafId(write.conversationId)
                    dao.insert(transitionEntry(write, plan.fromScene, anchor))
                    SceneTransitionResult.Applied(plan.fromScene, write.toScene)
                }
            }
        }
    }
}
