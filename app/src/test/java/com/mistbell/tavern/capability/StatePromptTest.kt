package com.mistbell.tavern.capability

import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.prompt.SegmentKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 没结算过的会话不增加提示词。结算之后，暗记不进消息，判定进下一轮可读的正文。 */
class StatePromptTest {
    @Test
    fun idlePlayAddsNoSegment() {
        val kinds = build(PlayPrompt()).trace.segments.map { it.kind }

        assertFalse(kinds.contains(SegmentKind.STATE))
        assertFalse(kinds.contains(SegmentKind.CHECK))
    }

    @Test
    fun openPlayStatesTheDefaultsWithoutAStoredCell() {
        val assembly = build(PlayPrompt(include = true))
        val messages = assembly.messages.joinToString("\n") { it.content }
        val kinds = assembly.trace.segments.map { it.kind }

        assertTrue(kinds.contains(SegmentKind.STATE))
        assertFalse(kinds.contains(SegmentKind.CHECK))
        assertTrue(messages.contains("体力 80"))
        assertFalse(messages.contains("暗记"))
    }

    @Test
    fun settledSheetHidesTheMarkAndKeepsTheCheck() {
        val check =
            StoredCheck(
                roll = 4,
                difficulty = BuiltInPlay.DIFFICULTY,
                modifier = 8,
                success = false,
                changes = "体力 80 改为 70。",
            )
        val assembly =
            build(
                PlayPrompt(
                    cells =
                        listOf(
                            StateCell(BuiltInPlay.VIGOR, "70"),
                            StateCell(BuiltInPlay.MARK, "true"),
                        ),
                    check = check,
                ),
            )
        val messages = assembly.messages.joinToString("\n") { it.content }
        val kinds = assembly.trace.segments.map { it.kind }

        assertTrue(kinds.indexOf(SegmentKind.STATE) < kinds.indexOf(SegmentKind.HISTORY))
        assertTrue(kinds.indexOf(SegmentKind.CHECK) < kinds.indexOf(SegmentKind.HISTORY))
        assertTrue(messages.contains("体力 70"))
        assertTrue(messages.contains("探路"))
        assertFalse(messages.contains("暗记"))
        assertTrue(assembly.ledger.entries.any { it.body.decision == Ledgers.PLAYER_ONLY })
    }

    @Test
    fun pendingCheckWithoutTheSheetDoesNotInventDefaultStats() {
        val check =
            StoredCheck(
                roll = 4,
                difficulty = BuiltInPlay.DIFFICULTY,
                modifier = 8,
                success = false,
                changes = "体力 80 改为 70。",
            )
        val assembly = build(PlayPrompt(check = check, include = true, includeState = false))
        val kinds = assembly.trace.segments.map { it.kind }

        assertFalse(kinds.contains(SegmentKind.STATE))
        assertTrue(kinds.contains(SegmentKind.CHECK))
    }

    @Test
    fun settledCellsWithoutAPendingCheckDoNotRepeatTheVerdict() {
        val assembly =
            build(
                PlayPrompt(
                    cells = listOf(StateCell(BuiltInPlay.VIGOR, "70")),
                    check = null,
                ),
            )
        val messages = assembly.messages.joinToString("\n") { it.content }
        val kinds = assembly.trace.segments.map { it.kind }

        assertTrue(kinds.contains(SegmentKind.STATE))
        assertFalse(kinds.contains(SegmentKind.CHECK))
        assertTrue(messages.contains("体力 70"))
        assertFalse(messages.contains("改为"))
    }

    private fun build(play: PlayPrompt) =
        PromptBuilder.build(
            PromptRequest(
                card = CharacterCard(name = "店员"),
                history =
                    listOf(
                        MessageEntity(
                            id = 1,
                            conversationId = 1,
                            role = "user",
                            content = "早",
                            createdAt = 1,
                        ),
                    ),
                userInput = "继续",
                macros = MacroContext.of(CharacterCard(name = "店员"), "旅人"),
                play = play,
            ),
        )
}
