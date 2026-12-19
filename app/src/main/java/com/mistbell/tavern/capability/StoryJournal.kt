package com.mistbell.tavern.capability

import com.mistbell.tavern.capability.scene.StoryDefinition

/** 故事记录分几段。 */
enum class StoryJournalSectionKind {
    /** 做过什么。 */
    EXPERIENCE,

    /** 已经知道的线索。 */
    CLUES,

    /** 状态怎么变过来的。 */
    CHANGES,

    /** 判定过什么。 */
    CHECKS,
}

/** 故事记录的一节：一个标题加若干行。 */
data class StoryJournalSection(
    val kind: StoryJournalSectionKind,
    val title: String,
    val lines: List<String>,
)

/**
 * 把路径上的玩法事实整理成玩家读得懂的几节。
 *
 * 只写宿主记下的东西，不替模型解释：
 * - 经历按发生的顺序，行动写结果句，场景切换写从哪到哪；
 * - 状态变化写「旧值 → 新值」，并带上这个键的取值范围；
 * - 判定历史照抄宿主独占的那句结果，不改写；
 * - 已知线索只列故事定义里「揭示后才算数」的键，没揭示的不出现。
 */
object StoryJournal {
    /** 没有内容的段落不出现：玩家看到空标题只会以为出错了。 */
    fun sections(
        records: List<PlayRecord>,
        rows: List<PlayRow>,
        definition: StoryDefinition?,
    ): List<StoryJournalSection> {
        val keys = definition?.keys ?: BuiltInPlay.keys
        return listOfNotNull(
            section(StoryJournalSectionKind.EXPERIENCE, "经历", experience(records, definition)),
            section(StoryJournalSectionKind.CLUES, "已知线索", clues(rows, definition)),
            section(StoryJournalSectionKind.CHANGES, "状态变化", changes(records, rows, keys)),
            section(StoryJournalSectionKind.CHECKS, "判定历史", checks(records)),
        )
    }

    private fun section(
        kind: StoryJournalSectionKind,
        title: String,
        lines: List<String>,
    ): StoryJournalSection? = if (lines.isEmpty()) null else StoryJournalSection(kind, title, lines)

    private fun experience(
        records: List<PlayRecord>,
        definition: StoryDefinition?,
    ): List<String> {
        val lines = mutableListOf<String>()
        records.forEach { record ->
            when (record.kind) {
                PlayRecordKind.ACTION -> {
                    val label = actionLabel(definition, record)
                    val detail = record.value
                    // 结果句本身常常以行动名开头，再加一次前缀就成了「辨认足迹：辨认足迹：…」。
                    lines +=
                        when {
                            detail.isBlank() -> label
                            detail.startsWith(label) -> detail
                            else -> label + "：" + detail
                        }
                }
                PlayRecordKind.SCENE ->
                    lines += sceneLabel(definition, record.path) + " → " + sceneLabel(definition, record.value)
                PlayRecordKind.CELL, PlayRecordKind.CHECK -> Unit
            }
        }
        return lines
    }

    private fun clues(
        rows: List<PlayRow>,
        definition: StoryDefinition?,
    ): List<String> {
        val revealKeys = definition?.keys?.filter { it.hiddenUntilRevealed } ?: return emptyList()
        return revealKeys.mapNotNull { key ->
            val row = rows.firstOrNull { it.path == key.path } ?: return@mapNotNull null
            if (!row.settled || row.retired) return@mapNotNull null
            if (row.value == key.defaultValue) return@mapNotNull null
            row.label + " " + StateText.shown(row.type, row.value)
        }
    }

    private fun changes(
        records: List<PlayRecord>,
        rows: List<PlayRow>,
        keys: List<StateKey>,
    ): List<String> {
        val previous = mutableMapOf<String, String>()
        val lines = mutableListOf<String>()
        records.filter { it.kind == PlayRecordKind.CELL }.forEach { record ->
            val key = keys.firstOrNull { it.path == record.path }
            val row = rows.firstOrNull { it.path == record.path }
            val from = previous.getOrPut(record.path) { key?.defaultValue.orEmpty() }
            val fallback = BuiltInPlay.label(record.path)
            val label = row?.label ?: key?.label?.ifBlank { fallback } ?: fallback
            lines += label + " " + shown(key, from) + " → " + shown(key, record.value) + range(row)
            previous[record.path] = record.value
        }
        return lines
    }

    private fun checks(records: List<PlayRecord>): List<String> =
        records.mapNotNull { record -> record.check?.let { SkillCheck.prose(it) } }

    /** 行动名用当前定义里的；定义里没有就沿用当时记下的文案。 */
    private fun actionLabel(
        definition: StoryDefinition?,
        record: PlayRecord,
    ): String {
        val fromDefinition =
            definition?.scenes
                ?.flatMap { it.actions }
                ?.firstOrNull { it.id == record.path }
                ?.label
        return fromDefinition ?: record.reason.ifBlank { record.path }
    }

    private fun sceneLabel(
        definition: StoryDefinition?,
        sceneId: String,
    ): String = definition?.scene(sceneId)?.label ?: sceneId

    private fun shown(
        key: StateKey?,
        value: String,
    ): String = if (key == null) value else StateText.shown(key.type, value)

    /** 取值范围写出来：玩家才知道这个数还能往哪边走。 */
    private fun range(row: PlayRow?): String {
        val min = row?.min
        val max = row?.max
        return when {
            min != null && max != null -> "（" + min + "–" + max + "）"
            max != null -> "（上限 " + max + "）"
            min != null -> "（下限 " + min + "）"
            else -> ""
        }
    }
}
