package com.mistbell.tavern.capability

/**
 * 内置的一份状态表。
 *
 * 规则不写在角色卡里，导出到酒馆时也不会多出一份卡上没有的字段。
 */
object BuiltInPlay {
    const val VIGOR = "vigor"
    const val COIN = "coin"
    const val STANCE = "stance"
    const val TAGS = "tags"
    const val MARK = "mark"

    const val VIGOR_MAX = 100L
    const val COIN_MAX = 999L
    const val VIGOR_DEFAULT = "80"
    const val CHECK_NAME = "探路"
    const val DIFFICULTY = 12
    const val VIGOR_STEP = 10L

    private const val CALM = "calm"
    private const val TENSE = "tense"
    private const val TEA = "tea"
    private const val LAMP = "lamp"

    val keys: List<StateKey> =
        listOf(
            StateKey(
                path = VIGOR,
                type = StateType.NUMBER,
                defaultValue = VIGOR_DEFAULT,
                writer = StateWriter.RULE,
                visibility = StateVisibility.MODEL,
                min = 0,
                max = VIGOR_MAX,
            ),
            StateKey(
                path = COIN,
                type = StateType.NUMBER,
                defaultValue = "0",
                writer = StateWriter.PLAYER,
                visibility = StateVisibility.MODEL,
                min = 0,
                max = COIN_MAX,
            ),
            StateKey(
                path = STANCE,
                type = StateType.ENUM,
                defaultValue = CALM,
                writer = StateWriter.PLAYER,
                visibility = StateVisibility.MODEL,
                members = listOf(CALM, TENSE),
            ),
            StateKey(
                path = TAGS,
                type = StateType.SET,
                defaultValue = "",
                writer = StateWriter.PLAYER,
                visibility = StateVisibility.MODEL,
                members = listOf(TEA, LAMP),
            ),
            StateKey(
                path = MARK,
                type = StateType.BOOLEAN,
                defaultValue = "false",
                writer = StateWriter.RULE,
                visibility = StateVisibility.PLAYER,
            ),
        )

    fun label(path: String): String {
        return when (path) {
            VIGOR -> "体力"
            COIN -> "钱"
            STANCE -> "姿态"
            TAGS -> "标记"
            MARK -> "暗记"
            else -> path
        }
    }

    /** 界面上的名字。库存和提示词仍用原来的英文值。 */
    fun choiceLabel(raw: String): String {
        return when (raw) {
            CALM -> "从容"
            TENSE -> "紧绷"
            TEA -> "茶"
            LAMP -> "灯"
            "true" -> "已点亮"
            "false" -> "未点亮"
            else -> raw
        }
    }

    fun key(path: String): StateKey? = keys.find { it.path == path }

    /** 状态键的显示名：故事定义给了名字就用它，旧演示键仍用这里的固定名字。 */
    fun label(key: StateKey): String = key.label.ifBlank { label(key.path) }
}
