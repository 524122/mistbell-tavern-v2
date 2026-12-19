package com.mistbell.tavern.capability

/**
 * 一条状态的定义。
 *
 * 每个键只有一个写者。模型不在写者里：它只能被规则或玩家落笔，不能自己改数。
 */
enum class StateType {
    NUMBER,
    ENUM,
    SET,
    BOOLEAN,
}

enum class StateWriter {
    RULE,
    PLAYER,
}

enum class StateVisibility {
    MODEL,
    PLAYER,
}

data class StateKey(
    val path: String,
    val type: StateType,
    val defaultValue: String,
    val writer: StateWriter,
    val visibility: StateVisibility,
    val min: Long? = null,
    val max: Long? = null,
    val members: List<String> = emptyList(),
    /** 故事定义里给玩家看的名字。空着就回落到旧内置表的固定名字。 */
    val label: String = "",
    /** 为真时先不进提示词：状态偏离默认值（被揭示）之后才注入。 */
    val hiddenUntilRevealed: Boolean = false,
)

/** 会话里这个键的当前值。作废或锁定之后，旧值留着，但不再接受写入。 */
data class StateCell(
    val path: String,
    val value: String,
    val locked: Boolean = false,
    val retired: Boolean = false,
)

data class StateWrite(
    val path: String,
    val value: String,
    val writer: StateWriter,
)

sealed class StateResult {
    data class Applied(
        val cell: StateCell,
    ) : StateResult()

    data class Rejected(
        val reason: String,
    ) : StateResult()
}

/**
 * 状态怎么写、怎么读。
 *
 * 拒绝的写入不返回新单元格，调用方继续用原来的值，旧值就不会被模型或另一个写者写回来。
 * schema 版本先固定为 1。库里没有行的旧会话按各键默认值读，不补写。
 */
object StateBook {
    const val SCHEMA = 1

    const val NO_KEY = "没有这个状态"
    const val RETIRED = "这个状态已经作废"
    const val LOCKED = "这个状态已锁定"
    const val WRONG_WRITER = "写者不对"
    const val OUT_OF_RANGE = "值不在允许的范围里"

    fun apply(
        keys: List<StateKey>,
        cells: List<StateCell>,
        write: StateWrite,
    ): StateResult {
        val key = keys.find { it.path == write.path }
        val current = cells.find { it.path == write.path }
        val reason =
            when {
                key == null -> NO_KEY
                current?.retired == true -> RETIRED
                current?.locked == true -> LOCKED
                key.writer != write.writer -> WRONG_WRITER
                canonical(key, write.value) == null -> OUT_OF_RANGE
                else -> null
            }
        val stored = key?.let { canonical(it, write.value) }
        return if (reason != null || key == null || stored == null) {
            StateResult.Rejected(reason ?: OUT_OF_RANGE)
        } else {
            StateResult.Applied(StateCell(key.path, stored))
        }
    }

    fun toggleLock(
        keys: List<StateKey>,
        cells: List<StateCell>,
        path: String,
        writer: StateWriter,
    ): StateResult {
        val key = keys.find { it.path == path }
        val current = cells.find { it.path == path }
        val value = current?.value ?: key?.defaultValue
        val reason =
            when {
                key == null || value == null -> NO_KEY
                key.writer != writer -> WRONG_WRITER
                current?.retired == true -> RETIRED
                else -> null
            }
        return if (reason != null || key == null || value == null) {
            StateResult.Rejected(reason ?: NO_KEY)
        } else {
            StateResult.Applied(StateCell(key.path, value, locked = current?.locked != true))
        }
    }

    fun retire(
        keys: List<StateKey>,
        cells: List<StateCell>,
        path: String,
        writer: StateWriter,
    ): StateResult {
        val key = keys.find { it.path == path }
        val current = cells.find { it.path == path }
        val value = current?.value ?: key?.defaultValue
        val reason =
            when {
                key == null || value == null -> NO_KEY
                key.writer != writer -> WRONG_WRITER
                else -> null
            }
        return if (reason != null || key == null || value == null) {
            StateResult.Rejected(reason ?: NO_KEY)
        } else {
            StateResult.Applied(StateCell(key.path, value, locked = current?.locked == true, retired = true))
        }
    }

    fun canonical(
        key: StateKey,
        raw: String,
    ): String? {
        return when (key.type) {
            StateType.NUMBER -> number(key, raw)
            StateType.ENUM -> raw.takeIf { it in key.members }
            StateType.SET -> set(key, raw)
            StateType.BOOLEAN -> raw.takeIf { it == "true" || it == "false" }
        }
    }

    private fun number(
        key: StateKey,
        raw: String,
    ): String? {
        val parsed = raw.toLongOrNull() ?: return null
        val low = key.min
        val high = key.max
        val inside = (low == null || parsed >= low) && (high == null || parsed <= high)
        return if (inside) parsed.toString() else null
    }

    private fun set(
        key: StateKey,
        raw: String,
    ): String? {
        if (raw.isBlank()) return ""
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.all { it in key.members }) parts.distinct().sorted().joinToString(",") else null
    }
}
