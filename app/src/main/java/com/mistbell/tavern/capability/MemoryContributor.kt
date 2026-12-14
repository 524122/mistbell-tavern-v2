package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.memory.BranchFacts
import com.mistbell.tavern.data.prompt.PromptRoles

/** 把选出来的事实和原句放进记忆席位。标题由这里决定。 */
object MemoryContributor {
    fun contribute(input: AssemblyInput): List<Contribution> {
        val memory = input.tuning.memory
        val inactive = inactive(memory)
        val active = memory.copy(facts = memory.facts.filter { it !in inactive })
        val blocks =
            MemorySelector.blocks(
                active,
                MacroRenderer.render(input.userInput, input.macros),
                input.tuning.contextTokens,
            )
        val pieces =
            listOfNotNull(
                blocks.facts?.let { Piece("已知事实", "会话记忆", "MEMORY", it, PromptRoles.SYSTEM) },
                blocks.recall?.let { Piece("早先原句", "会话记忆", "MEMORY", it, PromptRoles.SYSTEM) },
            )
        val included = pieces.mapIndexed { index, piece -> Contribution(Slot.MEMORY, index, piece) }
        val dropped =
            inactive.map { fact ->
                Contribution(
                    Slot.MEMORY,
                    0,
                    Piece("已知事实", "会话记忆", "MEMORY", fact.rawText, PromptRoles.SYSTEM),
                    Fate(included = false, dropNote = BranchFacts.LABEL, decision = Ledgers.INACTIVE),
                )
            }
        return included + dropped
    }

    private fun inactive(memory: MemoryPrompt): List<KnownFact> {
        val activeIds = memory.activeMessageIds ?: return emptyList()
        return memory.facts.filter { fact -> !BranchFacts.keeps(fact.sourceMessageId, activeIds) }
    }
}
