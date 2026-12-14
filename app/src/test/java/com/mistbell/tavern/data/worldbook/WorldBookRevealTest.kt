package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.data.chat.ActivePath
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.EntryVisibility
import com.mistbell.tavern.data.interop.RevealBy
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptAssembly
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.story.StoryOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 揭示是活跃路径的纯函数。未揭示的条目不进提示词，也不占预算。
 */
class WorldBookRevealTest {
    @Test
    fun hiddenEntryStaysOutUntilTheNextTurn() {
        val short = secret(content = CANARY)
        val hidden = build(userInput = "银铃在吗", history = emptyList(), secret = short)

        assertFalse(prompt(hidden).contains(CANARY))
        assertTrue(prompt(hidden).contains(TEA))
        assertEquals(Ledgers.HIDDEN, hiddenDecision(hidden))

        val revealed = build(userInput = "在吗", history = listOf(line(1, null, "user", "银铃响了")), secret = short)

        assertTrue(prompt(revealed).contains(CANARY))
        assertEquals(null, hiddenDecision(revealed))
    }

    @Test
    fun hiddenConstantDoesNotSpendBudget() {
        val assembly = build(userInput = "在吗", history = emptyList(), secret = secret(constant = true))

        assertTrue(prompt(assembly).contains(TEA))
        assertFalse(prompt(assembly).contains(CANARY))
        assertTrue(assembly.trace.segments.any { !it.injected && it.label.contains(WorldBookReveal.LABEL) })
    }

    @Test
    fun revealedConstantStaysInWithoutATriggerKey() {
        val assembly =
            build(
                userInput = "",
                history = listOf(line(1, null, "user", "银铃响了")),
                secret = secret(constant = true, content = CANARY),
            )

        assertTrue(prompt(assembly).contains(CANARY))
    }

    @Test
    fun discardedBranchDoesNotRevealTheActivePath() {
        val root = line(1, null, "user", "进门")
        val discarded = line(2, 1, "assistant", "银铃是假的")
        val active = line(3, 1, "user", "我留下")
        val path = ActivePath.of(listOf(root, discarded, active), 3)
        val assembly = build(userInput = "在吗", history = path, secret = secret(content = CANARY))

        assertFalse(path.any { it.content.contains("银铃") })
        assertFalse(prompt(assembly).contains(CANARY))
        assertEquals(Ledgers.HIDDEN, hiddenDecision(assembly))
    }

    @Test
    fun unchosenOptionDoesNotReveal() {
        val reply = "店里安静。\n" + StoryOptions.OPEN + "\n- 提起银铃\n- 离开\n```"
        val assembly =
            build(
                userInput = "在吗",
                history = listOf(line(1, null, "assistant", reply)),
                secret = secret(content = CANARY),
            )

        assertFalse(prompt(assembly).contains(CANARY))
        assertEquals(Ledgers.HIDDEN, hiddenDecision(assembly))
    }

    @Test
    fun revealKeyOutsideTheScanWindowStillUnlocksALaterTrigger() {
        val history =
            listOf(
                line(1, null, "user", "银铃在桌上"),
                line(2, 1, "user", "垫话"),
                line(3, 2, "user", "再垫"),
            )
        val assembly =
            build(
                userInput = "现在看看灯",
                history = history,
                secret = secret(content = CANARY, keys = listOf("灯")),
            )

        assertTrue(prompt(assembly).contains(CANARY))
    }

    @Test
    fun audienceFollowsWhoSpeaksTheKey() {
        val assistant = listOf(ScanMessage(text = "银铃响了", role = "assistant"))
        val player = listOf(ScanMessage(text = "银铃响了", role = "user"))
        val fromPlayer = secret(revealBy = RevealBy.PLAYER)
        val fromCharacter = secret(revealBy = RevealBy.CHARACTER)

        assertFalse(WorldBookReveal.revealed(fromPlayer, assistant))
        assertTrue(WorldBookReveal.revealed(fromPlayer, player))
        assertTrue(WorldBookReveal.revealed(fromCharacter, assistant))
        assertFalse(WorldBookReveal.revealed(fromCharacter, player))
    }

    @Test
    fun hiddenEntryWithoutKeysNeverReveals() {
        val entry = secret(keys = listOf("灯")).copy(revealKeys = emptyList())

        assertFalse(WorldBookReveal.revealed(entry, listOf(ScanMessage(text = "银铃", role = "user"))))
    }

    private fun build(
        userInput: String,
        history: List<MessageEntity>,
        secret: WorldBookEntry = secret(),
    ) = PromptBuilder.build(
        PromptRequest(
            card = CharacterCard(name = "掌柜"),
            history = history,
            userInput = userInput,
            macros = MacroContext.of(CharacterCard(name = "掌柜"), "旅人"),
            worldBook = WorldBook(name = "店", entries = listOf(secret, tea())),
            contextTokens = CONTEXT,
        ),
    )

    private fun secret(
        constant: Boolean = false,
        content: String = "秘".repeat(FORTY) + CANARY,
        keys: List<String> = listOf("在吗"),
        revealBy: RevealBy = RevealBy.ANY,
    ) = WorldBookEntry(
        uid = 1,
        content = content,
        keys = keys,
        constant = constant,
        visibility = EntryVisibility.HIDDEN,
        revealKeys = listOf("银铃"),
        revealBy = revealBy,
    )

    private fun tea() = WorldBookEntry(uid = 2, content = TEA, keys = listOf("在吗"), insertionOrder = 1)

    private fun line(
        id: Long,
        parentId: Long?,
        role: String,
        content: String,
    ) = MessageEntity(
        id = id,
        conversationId = 1,
        role = role,
        content = content,
        createdAt = id,
        parentId = parentId,
    )

    private fun prompt(assembly: PromptAssembly): String {
        return assembly.messages.joinToString("\n") { it.content }
    }

    private fun hiddenDecision(assembly: PromptAssembly): String? {
        return assembly.ledger.entries.firstOrNull { it.body.decision == Ledgers.HIDDEN }?.body?.decision
    }

    private companion object {
        const val CANARY = "谜底朱砂印"
        const val TEA = "柜台上有茶"
        const val CONTEXT = 80
        const val FORTY = 40
    }
}
