package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateType

/**
 * 展示行动时的过期校验令牌。
 *
 * 令牌只描述「哪份定义、哪个场景、哪片活跃叶、路径上第几次事件」；
 * 结算时任何一项对不上都按过期拒绝，不掷骰、不写行、不追加消息。
 */
data class OfferToken(
    val storyId: String,
    val version: Int,
    val sceneId: String,
    val leafMessageId: Long?,
    val revision: Long,
)

/** 展示给玩家的可用行动。只带动作、公开风险与令牌；隐藏前提的名字和值绝不进来。 */
data class ActionOffer(
    val actionId: String,
    val label: String,
    val risk: String?,
    val token: OfferToken,
)

sealed class ActionDecision {
    data class Allowed(
        val action: SceneAction,
    ) : ActionDecision()

    data class Rejected(
        val reason: String,
    ) : ActionDecision()
}

/**
 * 由故事定义与当前路径折叠结果算出可用行动，并在执行时复核令牌与前提。
 *
 * 不做文本匹配：卡名、台词、输入关键词、模型选项都不会变成行动。
 * 绑定缺失、版本不符、场景冲突或行动定义不自洽时返回空列表，不补默认行动。
 */
object ActionResolver {
    const val STALE = "行动报价已过期"
    const val UNAVAILABLE = "当前不能做这个行动"

    fun offers(snapshot: PlaySnapshot): List<ActionOffer> {
        val scene = snapshot.scene
        val definition = usableDefinition(snapshot)
        val sceneId = scene.sceneId
        val sceneDefinition = if (definition != null && sceneId != null) definition.scene(sceneId) else null
        val token =
            if (definition != null && sceneId != null) {
                OfferToken(definition.id, definition.version, sceneId, snapshot.activeLeafId, snapshot.revision)
            } else {
                null
            }
        val keys = scene.keys
        return if (definition == null || sceneDefinition == null || token == null) {
            emptyList()
        } else {
            sceneDefinition.actions
                .filter { action -> action.validFor(keys) && holds(action.needs, keys, snapshot.cells) }
                .map { action -> ActionOffer(action.id, action.label, action.risk, token) }
        }
    }

    /** 执行时的复核：令牌、场景、前提任一不符都拒绝；拒绝原因不指出是哪条隐藏条件。 */
    fun decide(
        snapshot: PlaySnapshot,
        actionId: String,
        token: OfferToken,
    ): ActionDecision {
        val scene = snapshot.scene
        val definition = usableDefinition(snapshot)
        val sceneId = scene.sceneId
        val current =
            if (definition != null && sceneId != null) {
                OfferToken(definition.id, definition.version, sceneId, snapshot.activeLeafId, snapshot.revision)
            } else {
                null
            }
        val action =
            if (definition != null && sceneId != null) {
                definition.scene(sceneId)?.actions?.firstOrNull { it.id == actionId }
            } else {
                null
            }
        return when {
            current == null -> ActionDecision.Rejected(UNAVAILABLE)
            token != current -> ActionDecision.Rejected(STALE)
            action == null -> ActionDecision.Rejected(UNAVAILABLE)
            !action.validFor(scene.keys) || !holds(action.needs, scene.keys, snapshot.cells) ->
                ActionDecision.Rejected(UNAVAILABLE)
            else -> ActionDecision.Allowed(action)
        }
    }

    /** 绑定命中本机定义且场景无冲突时才有定义可用；失败即关闭。 */
    private fun usableDefinition(snapshot: PlaySnapshot): StoryDefinition? {
        val scene = snapshot.scene
        val definition = snapshot.definition
        val binding = scene.binding
        val matches =
            definition != null && binding != null &&
                definition.id == binding.storyId && definition.version == binding.version
        return definition.takeIf { matches && scene.conflict == null && scene.sceneId != null }
    }

    private fun holds(
        conditions: List<StateCondition>,
        keys: List<StateKey>,
        cells: List<StateCell>,
    ): Boolean = conditions.all { condition -> holds(condition, keys, cells) }

    private fun holds(
        condition: StateCondition,
        keys: List<StateKey>,
        cells: List<StateCell>,
    ): Boolean {
        val key = keys.firstOrNull { it.path == condition.path }
        val cell = cells.firstOrNull { it.path == condition.path }
        return key != null && cell?.retired != true && compare(key, cell?.value ?: key.defaultValue, condition)
    }

    private fun compare(
        key: StateKey,
        value: String,
        condition: StateCondition,
    ): Boolean {
        return when (condition.op) {
            ConditionOp.EQUALS -> value == condition.value
            ConditionOp.NOT_EQUALS -> value != condition.value
            ConditionOp.AT_LEAST, ConditionOp.AT_MOST -> compareNumber(key, value, condition)
        }
    }

    private fun compareNumber(
        key: StateKey,
        value: String,
        condition: StateCondition,
    ): Boolean {
        val left = value.toLongOrNull()
        val right = condition.value.toLongOrNull()
        return key.type == StateType.NUMBER &&
            left != null &&
            right != null &&
            if (condition.op == ConditionOp.AT_LEAST) left >= right else left <= right
    }
}
