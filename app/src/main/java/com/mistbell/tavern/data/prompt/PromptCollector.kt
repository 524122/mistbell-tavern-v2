package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.worldbook.DropReason
import com.mistbell.tavern.data.worldbook.WorldBookReveal

/** 一条世界书条目渲染后的样子：注入用 text，溯源用 label 与 source。 */
internal data class BookEntry(
    val label: String,
    val source: String,
    val text: String,
    /** true = 落在角色定义前；其余位置一律在角色定义后。 */
    val beforeCharacter: Boolean,
)

/** 命中了却没注入的条目，连同它被丢掉的原因。 */
internal data class DroppedEntry(
    val entry: BookEntry,
    val reason: DropReason,
)

/** 一次触发筛完之后的分组：角色定义前、角色定义后、没注入的。 */
internal data class WorldBookParts(
    val beforeCharacter: List<BookEntry>,
    val afterCharacter: List<BookEntry>,
    val dropped: List<DroppedEntry>,
)

/**
 * 收集装配结果：给模型的消息 + 给人看的溯源段。
 *
 * 单独一个文件而不是塞进 PromptBuilder：detekt 的 TooManyFunctions 按文件计数，
 * 而世界书接入之后那个文件里的函数已经不少了。
 */
internal class PromptCollector {
    val segments = mutableListOf<PromptSegment>()
    val messages = mutableListOf<PromptMessage>()

    fun add(
        label: String,
        source: String,
        kind: SegmentKind,
        text: String,
        role: String,
    ) {
        segments += segmentOf(label, source, kind, text, true)
        messages += PromptMessage(role = role, content = text)
    }

    /**
     * 同一位置的多条世界书条目合成一条消息（贴近酒馆的世界书块），
     * 溯源仍按条目逐条记：用户要能看出每条是被哪个词带进来的。
     */
    fun addGroup(
        role: String,
        entries: List<BookEntry>,
    ) {
        if (entries.isEmpty()) return
        entries.forEach { segments += segmentOf(it.label, it.source, SegmentKind.WORLD_BOOK, it.text, true) }
        messages += PromptMessage(role = role, content = entries.joinToString("\n") { it.text })
    }

    /** 命中了却没注入的条目：只进溯源，不进消息。 */
    fun addDropped(dropped: DroppedEntry) {
        val reason =
            when (dropped.reason) {
                DropReason.OVER_BUDGET -> "超预算未注入"
                DropReason.STOPPED_AFTER_OVERFLOW -> "排在超预算条目之后未注入"
                DropReason.NOT_REVEALED -> WorldBookReveal.LABEL
            }
        val item = dropped.entry
        segments += segmentOf(item.label + " · " + reason, item.source, SegmentKind.WORLD_BOOK, item.text, false)
    }

    /** 不是世界书预算丢掉的：记忆里来自另一条分支的事实走这里，种类保持原样。 */
    fun addKeptOut(
        label: String,
        source: String,
        kind: SegmentKind,
        text: String,
    ) {
        segments += segmentOf(label, source, kind, text, false)
    }

    private fun segmentOf(
        label: String,
        source: String,
        kind: SegmentKind,
        text: String,
        injected: Boolean,
    ): PromptSegment {
        return PromptSegment(
            label = label,
            source = source,
            kind = kind,
            text = text,
            tokens = TokenEstimator.estimate(text),
            injected = injected,
        )
    }
}
