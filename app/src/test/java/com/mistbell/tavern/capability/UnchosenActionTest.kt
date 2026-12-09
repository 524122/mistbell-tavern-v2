package com.mistbell.tavern.capability

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.story.StoryOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 玩家没选的行动不能进世界书、原句召回和抽取对话。
 *
 * 玩家实际发出的那句仍要保留。正文里本来就有的词也仍要能命中。
 */
class UnchosenActionTest {
    @Test
    fun worldBookIgnoresTheUnchosenAction() {
        val texts = included(key = "码头", content = DOCK, userInput = CHOSEN, history = listOf(assistant()))

        assertEquals(emptyList<String>(), texts)
    }

    @Test
    fun worldBookStillMatchesProseAndThePlayersChoice() {
        val fromProse =
            included(
                key = "码头",
                content = DOCK,
                userInput = CHOSEN,
                history = listOf(assistant("雾从码头漫过来。")),
            )
        val fromChoice =
            included(
                key = "留在",
                content = STAY,
                userInput = "再坐一会",
                history = listOf(assistant(), HistoryLine(2, "user", CHOSEN)),
            )

        assertEquals(listOf(DOCK), fromProse)
        assertEquals(listOf(STAY), fromChoice)
    }

    @Test
    fun recallDropsTheUnchosenActionAndKeepsTheChoice() {
        val lines = aged(assistant(), HistoryLine(2, "user", CHOSEN))

        assertNull(recall(lines, "码头"))
        assertEquals("## 早先原句\n$CHOSEN", recall(lines, "留在"))
    }

    @Test
    fun extractDialogueDropsTheUnchosenAction() {
        val dialogue =
            StoryOptions.dialogueLine("assistant", assistant().text) +
                "\n" +
                StoryOptions.dialogueLine("user", CHOSEN)

        assertEquals("assistant: $PROSE\nuser: $CHOSEN", dialogue)
    }

    private fun included(
        key: String,
        content: String,
        userInput: String,
        history: List<HistoryLine>,
    ): List<String> {
        val book = WorldBook(entries = listOf(WorldBookEntry(uid = 1, keys = listOf(key), content = content)))
        val input =
            AssemblyInput(
                card = CharacterCard(name = "掌柜"),
                history = history,
                userInput = userInput,
                macros = MacroContext(charName = "掌柜", userName = "旅人"),
                worldBook = book,
                tuning = PromptTuning(CONTEXT),
            )
        return WorldBookContributor.contribute(input).filter { it.fate.included }.map { it.piece.text }
    }

    private fun assistant(prose: String = PROSE): HistoryLine {
        val block = StoryOptions.OPEN + "\n- " + REJECTED + "\n- " + CHOSEN + "\n```"
        return HistoryLine(1, "assistant", prose + "\n" + block)
    }

    private fun aged(vararg head: HistoryLine): List<HistoryLine> {
        val padding =
            List(MemorySelector.RECENT_EXCLUDE) { index ->
                HistoryLine(head.size + 1L + index, "user", "嗯")
            }
        return head.toList() + padding
    }

    private fun recall(
        lines: List<HistoryLine>,
        query: String,
    ): String? =
        MemorySelector
            .blocks(MemoryPrompt(enabled = true, recall = RecallLines.from(lines)), query, CONTEXT)
            .recall

    private companion object {
        const val PROSE = "店里只有一盏灯。"
        const val CHOSEN = "留在店里"
        const val REJECTED = "去码头"
        const val DOCK = "码头很吵。"
        const val STAY = "人留了下来。"
        const val CONTEXT = 8000
    }
}
