package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Fate
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.OrderedContributions
import com.mistbell.tavern.core.Piece
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 历史窗口：装不下时只留最新的连续后缀，旧的截断但不丢溯源。 */
class HistoryWindowTest {
    @Test
    fun dropsOldestAndKeepsNewestSuffix() {
        val fitted = HistoryWindow.fit(ordered(history(1, "一一一"), history(2, "二二二"), history(3, "三三三")), 6)

        assertEquals(listOf(2L, 3L), fitted.included.map { it.fate.messageId })
        assertEquals(listOf(1L), fitted.dropped.map { it.fate.messageId })
        assertEquals(Ledgers.TRUNCATED, fitted.dropped.single().fate.decision)
        assertEquals(HistoryWindow.LABEL, fitted.dropped.single().fate.dropNote)
        assertFalse(fitted.dropped.single().fate.included)
    }

    @Test
    fun neverSplitsTheWindowInTheMiddle() {
        val fitted =
            HistoryWindow.fit(
                ordered(history(1, "一一一一"), history(2, "二二二二"), history(3, "三三三三"), history(4, "四四四四")),
                9,
            )

        assertEquals(listOf(3L, 4L), fitted.included.map { it.fate.messageId })
        assertEquals(listOf(1L, 2L), fitted.dropped.map { it.fate.messageId })
    }

    @Test
    fun nonHistorySegmentsConsumeTheBudgetFirst() {
        val fixed = Contribution(Slot.CHARACTER, 0, Piece("角色", "角色卡", "CHARACTER", "角".repeat(10), PromptRoles.SYSTEM))
        val ordered =
            OrderedContributions(
                included = listOf(fixed, history(1, "一一一"), history(2, "二二二"), history(3, "三三三")),
                dropped = emptyList(),
            )

        val fitted = HistoryWindow.fit(ordered, 16)

        assertEquals(listOf(2L, 3L), fitted.included.mapNotNull { it.fate.messageId })
        assertEquals(listOf(1L), fitted.dropped.mapNotNull { it.fate.messageId })
    }

    @Test
    fun keepsEverythingWhenItFits() {
        val original = ordered(history(1, "一一一"), history(2, "二二二"))

        val fitted = HistoryWindow.fit(original, 100)

        assertEquals(original, fitted)
    }

    @Test
    fun promptDropsEarlyHistoryAndKeepsItInTheTrace() {
        val history =
            (1..20).map { index ->
                MessageEntity(
                    id = index.toLong(),
                    conversationId = 1L,
                    role = "user",
                    content = "旧消息" + index.toString().padStart(2, '0') + "垫".repeat(20),
                    createdAt = index.toLong(),
                )
            }
        val card = CharacterCard(name = "林岚")
        val assembly =
            PromptBuilder.build(
                PromptRequest(
                    card = card,
                    history = history,
                    userInput = "后来呢",
                    macros = MacroContext.of(card, "旅人"),
                    contextTokens = 200,
                ),
            )

        val injected = assembly.messages.joinToString("\n") { it.content }
        assertFalse(injected.contains("旧消息01"))
        assertTrue(injected.contains("旧消息20"))
        val truncated = assembly.ledger.entries.filter { it.body.decision == Ledgers.TRUNCATED }
        assertTrue(truncated.isNotEmpty())
        assertTrue(truncated.all { it.slot == Slot.HISTORY.name })
        assertTrue(assembly.trace.droppedSegments().any { it.label.contains(HistoryWindow.LABEL) })
    }

    private fun ordered(vararg history: Contribution): OrderedContributions =
        OrderedContributions(included = history.toList(), dropped = emptyList())

    private fun history(
        id: Long,
        text: String,
    ): Contribution =
        Contribution(
            slot = Slot.HISTORY,
            order = id.toInt(),
            piece = Piece("历史消息", "会话记录", "HISTORY", text, PromptRoles.USER),
            fate = Fate(messageId = id),
        )
}
