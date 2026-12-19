package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateWriter

/** 一条前提条件。只读状态与场景，不读卡名、台词、玩家输入或模型输出。 */
data class StateCondition(
    val path: String,
    val op: ConditionOp,
    val value: String,
)

enum class ConditionOp {
    EQUALS,
    NOT_EQUALS,
    AT_LEAST,
    AT_MOST,
}

/** 检定规格：沿用宿主内置的 d20 加值公式，属性、难度由行动给出。 */
data class CheckSpec(
    val attribute: String,
    val difficulty: Int,
)

/**
 * 一次行动对状态的一笔写入。
 *
 * 写者固定是规则；越界、锁定、作废都按 StateBook 拒绝，整次结算一起回滚。
 */
sealed class StateEffect {
    data class Set(
        val path: String,
        val value: String,
    ) : StateEffect()

    data class Add(
        val path: String,
        val delta: Long,
    ) : StateEffect()
}

/** 行动的结果：写状态、揭示线索，或切到另一个场景。 */
data class ActionOutcome(
    val writes: List<StateEffect> = emptyList(),
    val reveals: List<String> = emptyList(),
    val transition: String? = null,
)

/**
 * 一个由宿主定义、可被玩家执行的规则行动。
 *
 * id 跨版本稳定，记录里存 id 不存文案；改效果语义要升故事的 version。
 * risk 是作者写好的公开风险与代价，隐藏前提与保密后果都不能写进来。
 * 有检定时按成败二选一；没有检定时 success 就是唯一结果。
 */
data class SceneAction(
    val id: String,
    val label: String,
    val risk: String? = null,
    val needs: List<StateCondition> = emptyList(),
    val check: CheckSpec? = null,
    val success: ActionOutcome,
    val failure: ActionOutcome? = null,
) {
    /** 有检定就一定要有明确的失败结果，避免失败时悄悄落到成功分支。 */
    fun outcomeFor(succeeded: Boolean): ActionOutcome? {
        if (check == null) return success
        return if (succeeded) success else failure
    }

    /** 行动定义自身是否一致：状态效果只能写规则键，条件只能引用可比较的键。 */
    fun validFor(keys: List<StateKey>): Boolean {
        val byPath = keys.associateBy { it.path }
        val conditionsOk = needs.all { condition -> condition.validFor(byPath[condition.path]) }
        val checkOk =
            check?.let { spec ->
                byPath[spec.attribute]?.type == StateType.NUMBER && failure != null
            } ?: true
        val outcomesOk =
            listOfNotNull(success, failure).all { outcome ->
                outcome.writes.all { effect -> targetOf(effect)?.let(byPath::get)?.writer == StateWriter.RULE }
            }
        return conditionsOk && checkOk && outcomesOk
    }

    private fun targetOf(effect: StateEffect): String =
        when (effect) {
            is StateEffect.Set -> effect.path
            is StateEffect.Add -> effect.path
        }
}

private fun StateCondition.validFor(key: StateKey?): Boolean {
    if (key == null) return false
    return when (key.type) {
        StateType.NUMBER -> value.toLongOrNull() != null
        StateType.BOOLEAN -> op == ConditionOp.EQUALS || op == ConditionOp.NOT_EQUALS
        StateType.ENUM, StateType.SET -> op == ConditionOp.EQUALS || op == ConditionOp.NOT_EQUALS
    }
}
