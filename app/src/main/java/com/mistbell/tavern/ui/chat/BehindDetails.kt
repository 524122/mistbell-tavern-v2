package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.InjectionTrace

/** 幕后详情的一行：一个标题加一段说明。 */
data class BehindLine(
    val title: String,
    val detail: String,
)

/**
 * 幕后详情：这一次模型到底看到了什么。
 *
 * 注入溯源给每一段的来源、原文与 token；预算给这次占了多少；
 * 判定明细给宿主独占的结果句；原始记忆给抽取出来的原文。
 * 世界书命中哪几条也在溯源的段落里，不另造一套说法。
 */
object BehindDetails {
    private const val TEXT_LIMIT = 160

    fun lines(
        trace: InjectionTrace?,
        memories: List<MemoryFact>,
        checks: List<StoredCheck>,
        contextTokens: Int,
    ): List<BehindLine> {
        val lines = mutableListOf<BehindLine>()
        lines += budget(trace, contextTokens)
        lines += segments(trace)
        lines += checkLines(checks)
        lines += memoryLines(memories)
        return lines
    }

    /** 这次装配占了多少上下文。预算越小越要看得见。 */
    private fun budget(
        trace: InjectionTrace?,
        contextTokens: Int,
    ): List<BehindLine> {
        if (trace == null) return listOf(BehindLine("预算", "还没有发过消息。"))
        val used = trace.totalTokens()
        val room = if (contextTokens > 0) " / " + contextTokens + " token" else " token"
        return listOf(BehindLine("预算", "约 " + used + room))
    }

    /** 每一段从哪来、原文是什么、占了多少。命中却没注入的也要写出来。 */
    private fun segments(trace: InjectionTrace?): List<BehindLine> {
        if (trace == null) return emptyList()
        return trace.segments.map { segment ->
            val mark = if (segment.injected) "" else " · 命中但没注入"
            BehindLine(
                segment.label + "（" + segment.source + "）",
                shorten(segment.text) + " · " + segment.tokens + " token" + mark,
            )
        }
    }

    /** 判定明细：宿主独占的结果句，以及这条判定讲过没有。 */
    private fun checkLines(checks: List<StoredCheck>): List<BehindLine> =
        checks.map { check ->
            val state = if (check.pendingPrompt) "（还没讲）" else "（已讲过）"
            BehindLine(check.name, SkillCheck.prose(check) + state)
        }

    /** 原始记忆：抽取出来的原话、类型、状态和来源消息。 */
    private fun memoryLines(memories: List<MemoryFact>): List<BehindLine> =
        memories.map { fact ->
            val source = fact.sourceMessageId?.let { "来自消息 " + it } ?: "没有来源消息"
            BehindLine(fact.type + " · " + statusText(fact.status), fact.rawText + " · " + source)
        }

    private fun statusText(status: FactStatus): String =
        when (status) {
            FactStatus.ACTIVE -> "还有效"
            FactStatus.LOCKED -> "已锁定"
            FactStatus.SUPERSEDED -> "已作废"
        }

    /** 段落原文可能很长，界面上只留开头一段。 */
    private fun shorten(text: String): String {
        val flat = text.replace("\n", " ").trim()
        return if (flat.length <= TEXT_LIMIT) flat else flat.take(TEXT_LIMIT) + "…"
    }
}
