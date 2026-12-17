package com.mistbell.tavern.host

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateBook
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateResult
import com.mistbell.tavern.capability.StateText
import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateWrite
import com.mistbell.tavern.capability.StateWriter
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.ActionDecision
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.ActionResult
import com.mistbell.tavern.capability.scene.ActionSeed
import com.mistbell.tavern.capability.scene.OfferToken
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.capability.scene.SceneAction
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StateChange
import com.mistbell.tavern.capability.scene.StateEffect
import com.mistbell.tavern.capability.scene.StoryDefinition
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.play.ActionWrite
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.data.repository.ActionRecorder
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.EmptyActionRecorder
import kotlinx.coroutines.CancellationException

/** 玩家点一次行动提交的东西：行动 id 与展示时拿到的过期校验令牌。 */
data class ActionRequest(
    val conversationId: Long,
    val actionId: String,
    val token: OfferToken,
)

sealed class ActionExecution {
    /** 结算已提交：行动消息、状态、场景与判定一起落库，之后才发起叙述请求。 */
    data class Applied(
        val result: ActionResult,
        val actionMessageId: Long,
    ) : ActionExecution()

    /** 令牌过期或行动不可用：没有掷骰、没有写行、没有追加消息。 */
    data class Rejected(
        val reason: String,
    ) : ActionExecution()

    data class Failed(
        val reason: String,
    ) : ActionExecution()
}

/**
 * 规则行动唯一的副作用入口。
 *
 * 一个事务里完成：重读路径与折叠、复核令牌与前提、追加行动消息、用 [ActionSeed] 掷骰、
 * 写状态与场景转换事件、记判定与行动记录；任一步失败整笔回滚。
 * 事务提交后的叙述请求不在这里，由调用方另起一轮，不重新掷骰、不重新扣费。
 *
 * 模型输出、卡字段、台词与自由输入都不会走到这里。
 */
class ActionExecutor(
    private val chat: ChatRepository,
    private val play: PlayStore,
    private val recorder: ActionRecorder = EmptyActionRecorder,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun execute(request: ActionRequest): ActionExecution {
        return try {
            play.transact { settle(request) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: RejectedSettlement) {
            ActionExecution.Rejected(error.reason)
        } catch (error: Exception) {
            ActionExecution.Failed(error.message?.takeIf { it.isNotBlank() } ?: FAILED)
        }
    }

    private suspend fun PlayStore.settle(request: ActionRequest): ActionExecution {
        val snapshot = read(request.conversationId)
        val definition = snapshot.definition
        val decision = ActionResolver.decide(snapshot, request.actionId, request.token)
        val sceneId = snapshot.scene.sceneId
        if (definition == null || decision !is ActionDecision.Allowed || sceneId == null) {
            val reason = (decision as? ActionDecision.Rejected)?.reason ?: ActionResolver.UNAVAILABLE
            return ActionExecution.Rejected(reason)
        }
        val now = clock()
        val settlementId =
            chat.appendMessage(
                conversationId = request.conversationId,
                role = MessageRole.USER,
                content = decision.action.label,
                createdAt = now,
            )
        val plan = plan(definition, snapshot, decision.action, request, settlementId)
        val result = persist(plan, request.conversationId, settlementId, now)
        return ActionExecution.Applied(result, settlementId)
    }

    private fun plan(
        definition: StoryDefinition,
        snapshot: PlaySnapshot,
        action: SceneAction,
        request: ActionRequest,
        settlementId: Long,
    ): SettlementPlan {
        val sceneId = snapshot.scene.sceneId ?: reject()
        val seed = ActionSeed.of(request.conversationId, settlementId, action.id)
        val rolled = action.check?.let { spec -> SkillCheck.roll(snapshot.cells, definition.keys, seed, spec) }
        val outcome = action.outcomeFor(rolled?.success ?: true) ?: reject()
        val applied = applyWrites(definition.keys, snapshot.cells, outcome.writes)
        val changes = changeLines(definition.keys, applied.changes)
        val check =
            rolled?.let {
                StoredCheck(
                    roll = it.roll,
                    difficulty = it.difficulty,
                    modifier = it.modifier,
                    success = it.success,
                    changes = changes,
                    pendingPrompt = true,
                    name = action.label,
                )
            }
        val transition = outcome.transition
        if (transition != null && (definition.scene(transition) == null || transition == sceneId)) reject()
        val result =
            ActionResult(
                settlementId = settlementId,
                actionId = action.id,
                sceneBefore = sceneId,
                sceneAfter = transition ?: sceneId,
                check = check,
                changes = applied.changes,
                reveals = outcome.reveals,
                sentence = check?.let(SkillCheck::prose),
            )
        return SettlementPlan(result, applied.written, check, transition, action)
    }

    private suspend fun PlayStore.persist(
        plan: SettlementPlan,
        conversationId: Long,
        settlementId: Long,
        now: Long,
    ): ActionResult {
        plan.written.forEach { cell ->
            saveCell(
                CellWrite(
                    conversationId = conversationId,
                    cell = cell,
                    writer = StateWriter.RULE.name,
                    reason = plan.action.id,
                    turnId = settlementId,
                    updatedAt = now,
                    anchorMessageId = settlementId,
                ),
            )
        }
        plan.transition?.let { target -> move(plan, target, conversationId, settlementId, now) }
        val stored =
            plan.check?.let { check ->
                val id =
                    saveCheck(
                        CheckWrite(
                            conversationId = conversationId,
                            check = check,
                            turnId = settlementId,
                            createdAt = now,
                            anchorMessageId = settlementId,
                        ),
                    )
                check.copy(id = id, pendingPrompt = true)
            }
        val result = plan.result.copy(check = stored)
        recorder.record(
            ActionWrite(
                conversationId = conversationId,
                actionId = plan.action.id,
                label = plan.action.label,
                settlementId = settlementId,
                sentence = result.sentence,
                createdAt = now,
                anchorMessageId = settlementId,
            ),
        )
        return result
    }

    private suspend fun PlayStore.move(
        plan: SettlementPlan,
        target: String,
        conversationId: Long,
        settlementId: Long,
        now: Long,
    ) {
        val from = plan.result.sceneBefore ?: reject()
        val moved =
            transition(
                SceneTransitionWrite(
                    conversationId = conversationId,
                    toScene = target,
                    now = now,
                    expectedFrom = from,
                    actionId = plan.action.id,
                    anchorMessageId = settlementId,
                ),
            )
        if (moved is SceneTransitionResult.Rejected) throw RejectedSettlement(moved.reason)
    }

    private fun applyWrites(
        keys: List<StateKey>,
        cells: List<StateCell>,
        effects: List<StateEffect>,
    ): AppliedWrites {
        var working = cells
        val changes = mutableListOf<StateChange>()
        val written = mutableListOf<StateCell>()
        effects.forEach { effect ->
            val path = pathOf(effect)
            val key = keys.firstOrNull { it.path == path } ?: reject()
            val before = working.firstOrNull { it.path == path }?.value ?: key.defaultValue
            val result =
                StateBook.apply(keys, working, StateWrite(path, rawOf(effect, key.type, before), StateWriter.RULE))
            val cell =
                when (result) {
                    is StateResult.Rejected -> reject(result.reason)
                    is StateResult.Applied -> result.cell
                }
            working = working.filter { it.path != path } + cell
            if (cell.value != before) {
                changes += StateChange(path, before, cell.value, StateWriter.RULE)
                written += cell
            }
        }
        return AppliedWrites(written, changes)
    }

    private fun rawOf(
        effect: StateEffect,
        type: StateType,
        before: String,
    ): String =
        when (effect) {
            is StateEffect.Set -> effect.value
            is StateEffect.Add -> {
                if (type != StateType.NUMBER) reject()
                val current = before.toLongOrNull() ?: reject()
                (current + effect.delta).toString()
            }
        }

    private fun pathOf(effect: StateEffect): String =
        when (effect) {
            is StateEffect.Set -> effect.path
            is StateEffect.Add -> effect.path
        }

    private fun changeLines(
        keys: List<StateKey>,
        changes: List<StateChange>,
    ): String {
        return changes.joinToString("") { change ->
            val key = keys.firstOrNull { it.path == change.path } ?: return@joinToString ""
            key.label.ifBlank { change.path } +
                " " + StateText.shown(key.type, change.before) +
                " 改为 " + StateText.shown(key.type, change.after) + "。"
        }
    }

    private fun reject(reason: String = ActionResolver.UNAVAILABLE): Nothing = throw RejectedSettlement(reason)

    private class AppliedWrites(
        val written: List<StateCell>,
        val changes: List<StateChange>,
    )

    private class SettlementPlan(
        val result: ActionResult,
        val written: List<StateCell>,
        val check: StoredCheck?,
        val transition: String?,
        val action: SceneAction,
    )

    private class RejectedSettlement(
        val reason: String,
    ) : IllegalStateException(reason)

    private companion object {
        const val FAILED = "这一步没能完成，稍后再试。"
    }
}
