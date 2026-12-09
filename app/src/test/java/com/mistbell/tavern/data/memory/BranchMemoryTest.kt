package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 另一条分支抽出的事实不进当前路径的提示词。来源为空的旧事实仍保留。
 */
class BranchMemoryTest {
    @Test
    fun offPathFactIsRecordedAndNotInjected() {
        val assembly =
            PromptBuilder.build(
                request(
                    MemoryPrompt(
                        enabled = true,
                        facts = listOf(fact(1, ON_PATH, 1), fact(2, OFF_PATH, 9), fact(3, UNKNOWN, null)),
                        activeMessageIds = setOf(1),
                    ),
                ),
            )
        val prompt = assembly.messages.joinToString("\n") { it.content }
        val inactive = assembly.ledger.entries.filter { it.body.decision == Ledgers.INACTIVE }

        assertTrue(prompt.contains(ON_PATH))
        assertTrue(prompt.contains(UNKNOWN))
        assertFalse(prompt.contains(OFF_PATH))
        assertEquals(listOf(OFF_PATH), inactive.map { it.body.text })
        assertTrue(inactive.single().label.contains(BranchFacts.LABEL))
    }

    @Test
    fun missingActivePathDoesNotFilter() {
        val assembly =
            PromptBuilder.build(
                request(
                    MemoryPrompt(
                        enabled = true,
                        facts = listOf(fact(2, OFF_PATH, 9)),
                    ),
                ),
            )

        assertTrue(assembly.messages.joinToString("\n") { it.content }.contains(OFF_PATH))
    }

    @Test
    fun nullSourceStaysAndForeignSourceGoes() {
        assertTrue(BranchFacts.keeps(null, setOf(1)))
        assertTrue(BranchFacts.keeps(1, setOf(1)))
        assertFalse(BranchFacts.keeps(9, setOf(1)))
        assertFalse(BranchFacts.keeps(9, emptySet()))
    }

    private fun request(memory: MemoryPrompt) =
        PromptRequest(
            card = CharacterCard(name = "掌柜"),
            history = emptyList(),
            userInput = "后来呢",
            macros = MacroContext.of(CharacterCard(name = "掌柜"), "旅人"),
            memory = memory,
            contextTokens = CONTEXT,
        )

    private fun fact(
        id: Long,
        text: String,
        sourceMessageId: Long?,
    ) = KnownFact(
        id = id,
        type = "place",
        subject = "旅人",
        objectText = text,
        rawText = text,
        sourceMessageId = sourceMessageId,
    )

    private companion object {
        const val ON_PATH = "这条路径的灯"
        const val OFF_PATH = "另一支的码头"
        const val UNKNOWN = "说不清的雨"
        const val CONTEXT = 8000
    }
}
