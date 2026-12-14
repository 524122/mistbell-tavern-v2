package com.mistbell.tavern.data.interop

import kotlinx.serialization.json.JsonObject

/**
 * 世界书：一组按关键词触发的条目。
 *
 * 模型放在 interop 而不是 data/worldbook：解析与导出都按酒馆的格式来，
 * 与 CharacterCard / CardParser 是同一层；匹配、预算与存储在别的包里。
 */
data class WorldBook(
    val name: String = "",
    val description: String = "",
    /** 书级扫描深度（酒馆 character_book.scan_depth）；null = 原书没写，交给全局默认。 */
    val scanDepth: Int? = null,
    /** 书级 token 预算（酒馆 character_book.token_budget）；null = 原书没写。 */
    val tokenBudget: Int? = null,
    val recursiveScanning: Boolean? = null,
    val entries: List<WorldBookEntry> = emptyList(),
    /** 书级没被识别的字段：原样留着，导出时带回去（旧仓库在这上面丢过字段）。 */
    val extras: JsonObject? = null,
)

/**
 * 一条世界书条目。
 *
 * 字段名与酒馆对齐，导出时不用再做键名转换。内部只把两处收敛掉：
 * 概率统一成 0–1（酒馆写 0–100 百分数），位置统一成数字枚举（卡内嵌规范写的是字符串）。
 */
data class WorldBookEntry(
    val uid: Int,
    val comment: String = "",
    val content: String = "",
    val keys: List<String> = emptyList(),
    val secondaryKeys: List<String> = emptyList(),
    val enabled: Boolean = true,
    val constant: Boolean = false,
    val insertionOrder: Int = 0,
    /**
     * 酒馆的数字 position（0–7）。null = 原条目没写位置：导出时也不补，
     * 免得替酒馆做决定；注入阶段再按默认位置兜底。
     */
    val positionNumeric: Int? = null,
    /** 内部统一 0–1；导出时写回百分数。 */
    val probability: Double = 1.0,
    /** false = 不掷骰恒触发（酒馆的 useProbability）。 */
    val useProbability: Boolean = true,
    /** 只有 position = 4（atDepth）时才有意义，其余位置下是酒馆 UI 的残留值。 */
    val depth: Int? = null,
    val role: String? = null,
    /** 次键门控开关，酒馆默认 true。 */
    val selective: Boolean = true,
    val selectiveLogic: SelectiveLogic = SelectiveLogic.AND_ANY,
    /** null = 跟随全局；应用内不设全局开关，按关处理。 */
    val caseSensitive: Boolean? = null,
    val matchWholeWords: Boolean? = null,
    val scanDepth: Int? = null,
    val ignoreBudget: Boolean? = null,
    /** 顶层没被识别的字段，原样导出。 */
    val extras: JsonObject? = null,
    /** extensions 里没被识别的键，原样导出。 */
    val extensionExtras: JsonObject? = null,
    /**
     * 角色现在知不知道这条。默认已知，没写这个字段的旧书行为不变。
     *
     * 隐藏时要等 [revealKeys] 在活跃路径上出现才参与触发。揭示结果不放在字段里，
     * 它由路径现算，所以换一条分支不会把另一支已经说破的谜底带过来。
     */
    val visibility: EntryVisibility = EntryVisibility.KNOWN,
    val revealKeys: List<String> = emptyList(),
    /** 谁说出揭示词才算。默认路径上任何一句都可以。 */
    val revealBy: RevealBy = RevealBy.ANY,
) {
    val position: WorldBookPosition get() = WorldBookPosition.fromNumeric(positionNumeric)
}

/**
 * 注入位置，对应酒馆的 world_info_position 数字枚举。
 *
 * 声明顺序就是酒馆的数字：0=角色定义前、1=角色定义后、2/3=作者注释顶/底、4=atDepth、
 * 5/6=示例消息顶/底、7=outlet。重排会直接改掉互通的含义，别动顺序。
 *
 * UNKNOWN 兜住两种情况：原条目没写位置，以及写了但超出 0–7 的值。
 * 导出时靠 positionNumeric 区分这两者，注入阶段则一律按"角色定义后"兜底。
 */
enum class WorldBookPosition {
    BEFORE_CHAR,
    AFTER_CHAR,
    AUTHOR_NOTE_TOP,
    AUTHOR_NOTE_BOTTOM,
    AT_DEPTH,
    EXAMPLE_TOP,
    EXAMPLE_BOTTOM,
    OUTLET,
    UNKNOWN,
    ;

    /** 酒馆的数字位置；UNKNOWN 没有对应数字，用 -1 占位。 */
    val numeric: Int get() = if (this == UNKNOWN) -1 else ordinal

    /**
     * 卡内嵌书的规范 position 只有 before_char / after_char 两个取值，
     * 其余位置靠 extensions.position 里的数字表达，所以这里一律写 after_char。
     */
    val specName: String get() = if (this == BEFORE_CHAR) "before_char" else "after_char"

    companion object {
        fun fromNumeric(value: Int?): WorldBookPosition {
            if (value == null || value < 0) return UNKNOWN
            return WorldBookPosition.entries.getOrNull(value) ?: UNKNOWN
        }
    }
}

/**
 * 条目对角色是否已知。只有 hidden 会挡住注入；不认识的值按已知处理，避免把旧书藏起来。
 */
enum class EntryVisibility {
    KNOWN,
    HIDDEN,
}

/**
 * 揭示词要由谁说出来。
 *
 * 声明值与 `extensions.mistbell.reveal_by` 的字符串对应，不是数字枚举，可以加值但不能改已有名字的含义。
 */
enum class RevealBy {
    ANY,
    PLAYER,
    CHARACTER,
}

/**
 * 次键门控逻辑，对应酒馆的 selectiveLogic。
 *
 * 声明顺序就是酒馆的数字：0=AND_ANY、1=NOT_ALL、2=NOT_ANY、3=AND_ALL，别重排。
 */
enum class SelectiveLogic {
    AND_ANY,
    NOT_ALL,
    NOT_ANY,
    AND_ALL,
    ;

    val numeric: Int get() = ordinal

    companion object {
        fun fromNumeric(value: Int?): SelectiveLogic {
            if (value == null || value < 0) return AND_ANY
            return SelectiveLogic.entries.getOrNull(value) ?: AND_ANY
        }
    }
}
