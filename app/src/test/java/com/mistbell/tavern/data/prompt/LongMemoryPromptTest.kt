package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.capability.HistoryLine
import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.MemorySelector
import com.mistbell.tavern.capability.RecallLines
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 只验证记忆席位。
 *
 * 旧句后面多垫一楼，fromEnd 大于 40，避开等于阈值的包含边界。
 * 点名「冬雪」时，事实和原句都进入记忆段。换成「那场初雪你还记得吗」时，两者都不进入。
 * 这里不声称历史消息已从主提示词截断，也不证明系统能语义识别改述。
 */
class LongMemoryPromptTest {
    @Test
    fun namingTheOldObjectStillInjectsFactAndSentence() {
        assertSlidPastTheRecentWindow()
        val memory = memoryText(NAMED)

        assertTrue(memory.contains(FACT))
        assertTrue(memory.contains(OLD_LINE))
    }

    @Test
    fun rephrasingWithoutTheStoredWordsLeavesTheOldFactOut() {
        assertSlidPastTheRecentWindow()
        val memory = memoryText(REPHRASE)

        assertFalse(memory.contains("冬雪"))
        assertFalse(memory.contains(OLD_LINE))
        assertFalse(memory.contains(FACT))
    }

    private fun memoryText(userInput: String): String {
        val history = history()
        val lines = history.map { HistoryLine(it.id, it.role, it.content) }
        val assembly =
            PromptBuilder.build(
                PromptRequest(
                    card = CharacterCard(name = "掌柜"),
                    history = history,
                    userInput = userInput,
                    macros = MacroContext.of(CharacterCard(name = "掌柜"), "旅人"),
                    contextTokens = CONTEXT,
                    memory =
                        MemoryPrompt(
                            enabled = true,
                            facts = facts(),
                            recall = RecallLines.from(lines),
                        ),
                ),
            )
        return assembly.trace.segments
            .filter { it.kind == SegmentKind.MEMORY && it.injected }
            .joinToString("\n") { it.text }
    }

    private fun assertSlidPastTheRecentWindow() {
        val fromEnd = recallOfFirst().fromEnd

        assertTrue(fromEnd > MemorySelector.RECENT_EXCLUDE)
    }

    private fun recallOfFirst() = RecallLines.from(history().map { HistoryLine(it.id, it.role, it.content) }).first()

    private fun history(): List<MessageEntity> {
        val old = message(FIRST_ID, OLD_LINE)
        val padding =
            (1..MemorySelector.RECENT_EXCLUDE + 1).map { index ->
                message(FIRST_ID + index, "垫话")
            }
        return listOf(old) + padding
    }

    private fun facts(): List<KnownFact> {
        val fillers =
            (1..MemorySelector.CANDIDATE_CAP).map { index ->
                val token = "事" + index.toString().padStart(2, '0')
                KnownFact(index.toLong(), "likes", "配角", token, "配角喜欢$token")
            }
        val target = KnownFact((MemorySelector.CANDIDATE_CAP + 1).toLong(), "likes", "旅人", "冬雪", FACT)
        return fillers + target
    }

    private fun message(
        id: Long,
        content: String,
    ) = MessageEntity(id = id, conversationId = CONVERSATION, role = "user", content = content, createdAt = id)

    private companion object {
        const val CONVERSATION = 1L
        const val FIRST_ID = 1L
        const val CONTEXT = 8000
        const val OLD_LINE = "我喜欢冬雪"
        const val FACT = "旅人喜欢冬雪"
        const val NAMED = "冬雪后来怎样"
        const val REPHRASE = "那场初雪你还记得吗"
    }
}
