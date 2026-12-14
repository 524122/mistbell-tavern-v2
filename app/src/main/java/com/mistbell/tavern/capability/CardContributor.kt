package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.data.story.StoryOptions

/** 角色卡上的设定、系统提示、示例和后置指令。空字段不贡献。 */
object CardContributor {
    fun contribute(input: AssemblyInput): List<Contribution> {
        val card = input.card
        val source = "角色卡：" + card.name
        val rendered =
            listOf(
                Slot.CHARACTER to persona(input),
                Slot.SYSTEM to MacroRenderer.render(card.systemPrompt, input.macros),
                Slot.EXAMPLE to MacroRenderer.render(card.exampleMessage, input.macros),
                Slot.POST_HISTORY to MacroRenderer.render(card.postHistoryInstructions, input.macros),
            )
        val fromCard =
            rendered.mapNotNull { (slot, text) ->
                if (text.isBlank()) null else contribution(slot, label(slot), source, kind(slot), text)
            }
        val guide =
            Contribution(
                Slot.POST_HISTORY,
                GUIDE_ORDER,
                Piece("可选推进", "宿主", "POST_HISTORY", StoryOptions.GUIDE, PromptRoles.SYSTEM),
            )
        return fromCard + guide
    }

    private fun persona(input: AssemblyInput): String {
        val card = input.card
        return listOf(card.description, card.personality, card.scenario)
            .map { MacroRenderer.render(it, input.macros) }
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
    }

    private fun contribution(
        slot: Slot,
        label: String,
        source: String,
        kind: String,
        text: String,
    ): Contribution {
        return Contribution(slot, 0, Piece(label, source, kind, text, PromptRoles.SYSTEM))
    }

    private fun label(slot: Slot): String =
        when (slot) {
            Slot.SYSTEM -> "系统提示"
            Slot.EXAMPLE -> "对话示例"
            Slot.POST_HISTORY -> "后置指令"
            else -> "角色设定"
        }

    private fun kind(slot: Slot): String =
        when (slot) {
            Slot.SYSTEM -> "SYSTEM"
            Slot.EXAMPLE -> "EXAMPLE"
            Slot.POST_HISTORY -> "POST_HISTORY"
            else -> "CHARACTER"
        }

    private const val GUIDE_ORDER = 1
}
