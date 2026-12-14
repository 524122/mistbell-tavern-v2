package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.data.story.StoryOptions

/** 历史消息和本轮输入。历史不渲染宏。 */
object HistoryContributor {
    fun contribute(input: AssemblyInput): List<Contribution> {
        val history = input.history.mapIndexed { index, line -> historyOf(index, line) }
        val rendered = MacroRenderer.render(input.userInput, input.macros)
        if (rendered.isBlank()) return history
        val current =
            Contribution(
                Slot.INPUT,
                0,
                Piece("本轮输入", "用户", "USER", rendered, PromptRoles.USER),
            )
        return history + current
    }

    private fun historyOf(
        index: Int,
        line: HistoryLine,
    ): Contribution {
        return Contribution(
            Slot.HISTORY,
            index,
            Piece("历史消息", "会话记录", "HISTORY", StoryOptions.spoken(line.role, line.text), promptRole(line.role)),
            Fate(messageId = line.id),
        )
    }

    private fun promptRole(stored: String): String =
        when (stored) {
            "assistant" -> PromptRoles.ASSISTANT
            "system" -> PromptRoles.SYSTEM
            else -> PromptRoles.USER
        }
}
