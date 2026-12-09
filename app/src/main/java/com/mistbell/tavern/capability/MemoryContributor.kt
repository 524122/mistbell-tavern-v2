package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.prompt.PromptRoles

/** 把选出来的事实和原句放进记忆席位。标题由这里决定。 */
object MemoryContributor {
    fun contribute(input: AssemblyInput): List<Contribution> {
        val blocks =
            MemorySelector.blocks(
                input.tuning.memory,
                MacroRenderer.render(input.userInput, input.macros),
                input.tuning.contextTokens,
            )
        val pieces =
            listOfNotNull(
                blocks.facts?.let { Piece("已知事实", "会话记忆", "MEMORY", it, PromptRoles.SYSTEM) },
                blocks.recall?.let { Piece("早先原句", "会话记忆", "MEMORY", it, PromptRoles.SYSTEM) },
            )
        return pieces.mapIndexed { index, piece -> Contribution(Slot.MEMORY, index, piece) }
    }
}
