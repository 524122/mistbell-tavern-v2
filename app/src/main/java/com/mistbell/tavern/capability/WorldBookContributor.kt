package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookPosition
import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.data.prompt.TokenEstimator
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.data.worldbook.DropReason
import com.mistbell.tavern.data.worldbook.DroppedMatch
import com.mistbell.tavern.data.worldbook.ScanMessage
import com.mistbell.tavern.data.worldbook.WorldBookBudget
import com.mistbell.tavern.data.worldbook.WorldBookMatch
import com.mistbell.tavern.data.worldbook.WorldBookMatcher
import com.mistbell.tavern.data.worldbook.WorldBookScan

/**
 * 世界书贡献。预算和兜底位置与拆开之前的装配相同。
 *
 * 非「角色定义前 / 后」的位置仍按角色定义后注入，并在标签里写明原位置。
 */
object WorldBookContributor {
    private val supported = setOf(WorldBookPosition.BEFORE_CHAR, WorldBookPosition.AFTER_CHAR)

    fun contribute(input: AssemblyInput): List<Contribution> {
        val book = input.worldBook ?: return emptyList()
        val matches = WorldBookMatcher.match(book, scan(input))
        val texts = matches.associate { it.entry to MacroRenderer.render(it.entry.content, input.macros) }
        val sized = matches.map { it.copy(tokens = TokenEstimator.estimate(texts.getValue(it.entry))) }
        val budget = WorldBookBudget.budgetTokens(input.tuning.contextTokens, book)
        val selection = WorldBookBudget.select(sized, budget)
        val included =
            selection.included.mapIndexed { index, match ->
                entry(book, match, texts.getValue(match.entry), index, Fate())
            }
        val dropped =
            selection.dropped.map { item ->
                val fate = Fate(included = false, dropNote = note(item))
                entry(book, item.match, texts.getValue(item.match.entry), 0, fate)
            }
        return included + dropped
    }

    private fun entry(
        book: WorldBook,
        match: WorldBookMatch,
        text: String,
        order: Int,
        fate: Fate,
    ): Contribution {
        val item = match.entry
        val trigger = if (match.constant) "常驻" else "命中：" + match.matchedKeys.joinToString("、")
        val unsupported = item.positionNumeric != null && item.position !in supported
        val label = if (unsupported) "世界书 · 原位置 " + item.positionNumeric + " 暂不支持" else "世界书"
        val source = "世界书：" + book.name.ifBlank { "未命名" } + " · " + trigger
        val slot = if (item.position == WorldBookPosition.BEFORE_CHAR) Slot.BEFORE_CHAR else Slot.AFTER_CHAR
        return Contribution(slot, order, Piece(label, source, "WORLD_BOOK", text, PromptRoles.SYSTEM), fate)
    }

    private fun note(dropped: DroppedMatch): String =
        when (dropped.reason) {
            DropReason.OVER_BUDGET -> "超预算未注入"
            DropReason.STOPPED_AFTER_OVERFLOW -> "排在超预算条目之后未注入"
        }

    private fun scan(input: AssemblyInput): WorldBookScan {
        val rendered = MacroRenderer.render(input.userInput, input.macros)
        val current =
            if (rendered.isBlank()) {
                emptyList()
            } else {
                listOf(ScanMessage(input.macros.userName, rendered))
            }
        val history =
            input.history.map { line ->
                ScanMessage(name = speaker(line.role, input), text = StoryOptions.spoken(line.role, line.text))
            }
        return WorldBookScan(history + current)
    }

    private fun speaker(
        role: String,
        input: AssemblyInput,
    ): String =
        when (role) {
            "assistant" -> input.card.name
            "user" -> input.macros.userName
            else -> ""
        }
}
