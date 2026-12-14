package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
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
import com.mistbell.tavern.data.worldbook.WorldBookReveal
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
        val concealed = concealed(book, input)
        val visible = book.copy(entries = book.entries.filter { it !in concealed })
        val matches = WorldBookMatcher.match(visible, scan(input))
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
        return included + dropped + concealed.map { hidden(book, it, input) }
    }

    /**
     * 还没揭示的条目不进匹配，也就不占预算。
     * 当前这句玩家输入还没落进活跃路径：装配发生在落库之前，揭示从下一回合才生效。
     */
    private fun concealed(
        book: WorldBook,
        input: AssemblyInput,
    ): List<WorldBookEntry> {
        val messages = revealMessages(input)
        return book.entries.filter { entry ->
            entry.enabled && entry.content.isNotBlank() && !WorldBookReveal.revealed(entry, messages)
        }
    }

    private fun revealMessages(input: AssemblyInput): List<ScanMessage> {
        return input.history.map { line ->
            ScanMessage(
                name = speaker(line.role, input),
                text = StoryOptions.spoken(line.role, line.text),
                role = line.role,
            )
        }
    }

    private fun hidden(
        book: WorldBook,
        entry: WorldBookEntry,
        input: AssemblyInput,
    ): Contribution {
        val text = MacroRenderer.render(entry.content, input.macros)
        val source = "世界书：" + book.name.ifBlank { "未命名" } + " · 未揭示"
        val piece = Piece("世界书", source, "WORLD_BOOK", text, PromptRoles.SYSTEM)
        val fate = Fate(included = false, dropNote = WorldBookReveal.LABEL, decision = Ledgers.HIDDEN)
        val slot = if (entry.position == WorldBookPosition.BEFORE_CHAR) Slot.BEFORE_CHAR else Slot.AFTER_CHAR
        return Contribution(slot, 0, piece, fate)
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
            DropReason.NOT_REVEALED -> WorldBookReveal.LABEL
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
                ScanMessage(
                    name = speaker(line.role, input),
                    text = StoryOptions.spoken(line.role, line.text),
                    role = line.role,
                )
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
