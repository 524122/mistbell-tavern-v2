package com.mistbell.tavern.capability

import com.mistbell.tavern.capability.scene.CheckSpec

/**
 * 内置的一次检定。
 *
 * 随机数只从回合种子来，时钟不参与，同一条种子能重放。
 * 成功或失败都由这里改状态，不读模型写的数字。
 * 旧演示的「探路」保留原样；故事行动的检定由行动定义给出属性与难度，公式仍是宿主内置这一套。
 */
object SkillCheck {
    private const val FACES = 20
    private const val MIX_LEFT = 13
    private const val MIX_RIGHT = 17
    private const val MIX_SHIFT = 7
    private const val STEP_DIVISOR = 10L

    data class Outcome(
        val roll: Int,
        val difficulty: Int,
        val modifier: Int,
        val success: Boolean,
        val writes: List<StateCell>,
        val changes: String,
    )

    /** 一次故事行动检定的掷骰结果；写哪些状态由行动定义的另一半决定。 */
    data class CheckRoll(
        val roll: Int,
        val difficulty: Int,
        val modifier: Int,
        val success: Boolean,
    )

    fun resolve(
        cells: List<StateCell>,
        seed: Long,
    ): Outcome {
        val vigor = number(cells, BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT)
        val modifier = (vigor / STEP_DIVISOR).toInt()
        val roll = roll(seed)
        val success = roll + modifier >= BuiltInPlay.DIFFICULTY
        val writes = if (success) listOf(mark()) else listOf(vigorAfter(cells, vigor))
        val changes = if (success) "" else vigorChange(vigor, writes.first().value)
        return Outcome(roll, BuiltInPlay.DIFFICULTY, modifier, success, writes, changes)
    }

    /**
     * 按行动定义给的属性与难度掷一次检定。
     *
     * 属性的当前值（缺省用键表默认值）除以 10 作为调整值，沿用内置公式。
     */
    fun roll(
        cells: List<StateCell>,
        keys: List<StateKey>,
        seed: Long,
        spec: CheckSpec,
    ): CheckRoll {
        val key = keys.firstOrNull { it.path == spec.attribute }
        val raw = cells.firstOrNull { it.path == spec.attribute }?.value ?: key?.defaultValue ?: "0"
        val modifier = ((raw.toLongOrNull() ?: 0L) / STEP_DIVISOR).toInt()
        val rolled = roll(seed)
        return CheckRoll(rolled, spec.difficulty, modifier, rolled + modifier >= spec.difficulty)
    }

    fun prose(check: StoredCheck): String {
        val verdict = if (check.success) "成功" else "失败"
        val tail = if (check.changes.isEmpty()) "" else check.changes
        val name = check.name.ifBlank { BuiltInPlay.CHECK_NAME }
        return name +
            "：掷出 " + check.roll +
            "，调整 +" + check.modifier +
            "，难度 " + check.difficulty +
            "，" + verdict + "。" + tail
    }

    /** 宿主独占结果句时给模型的占位符：模型原样写回，宿主换成 [prose]。 */
    fun token(check: StoredCheck): String = "[[check:" + check.id + "]]"

    fun roll(seed: Long): Int {
        var mixed = seed xor (seed shl MIX_LEFT)
        mixed = mixed xor (mixed ushr MIX_SHIFT)
        mixed = mixed xor (mixed shl MIX_RIGHT)
        val positive = mixed and Long.MAX_VALUE
        return (positive % FACES).toInt() + 1
    }

    private fun mark(): StateCell = StateCell(BuiltInPlay.MARK, "true")

    private fun vigorAfter(
        cells: List<StateCell>,
        vigor: Long,
    ): StateCell {
        val key = BuiltInPlay.key(BuiltInPlay.VIGOR)
        val next = (vigor - BuiltInPlay.VIGOR_STEP).coerceAtLeast(key?.min ?: 0)
        val current = cells.find { it.path == BuiltInPlay.VIGOR }
        val written =
            if (key == null) {
                StateCell(BuiltInPlay.VIGOR, next.toString())
            } else {
                when (
                    val result =
                        StateBook.apply(
                            BuiltInPlay.keys,
                            cells,
                            StateWrite(BuiltInPlay.VIGOR, next.toString(), StateWriter.RULE),
                        )
                ) {
                    is StateResult.Applied -> result.cell
                    is StateResult.Rejected -> current ?: StateCell(BuiltInPlay.VIGOR, vigor.toString())
                }
            }
        return written
    }

    private fun vigorChange(
        before: Long,
        after: String,
    ): String {
        return if (before.toString() == after) {
            ""
        } else {
            BuiltInPlay.label(BuiltInPlay.VIGOR) + " " + before + " 改为 " + after + "。"
        }
    }

    private fun number(
        cells: List<StateCell>,
        path: String,
        defaultValue: String,
    ): Long {
        val raw = cells.find { it.path == path }?.value ?: defaultValue
        return raw.toLongOrNull() ?: defaultValue.toLong()
    }
}
