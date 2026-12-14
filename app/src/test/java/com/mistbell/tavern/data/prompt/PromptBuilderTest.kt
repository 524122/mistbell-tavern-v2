package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.story.StoryOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词装配的回归：顺序要对，溯源要能存能读，世界书落点与预算要对，宏渲染范围要对。
 */
class PromptBuilderTest {
    @Test
    fun assemblesSegmentsInOrder() {
        val assembly = build(sampleCard(), "在吗")

        val kinds = assembly.trace.segments.map { it.kind }

        assertEquals(
            listOf(
                SegmentKind.CHARACTER,
                SegmentKind.SYSTEM,
                SegmentKind.EXAMPLE,
                SegmentKind.HISTORY,
                SegmentKind.POST_HISTORY,
                SegmentKind.POST_HISTORY,
                SegmentKind.USER,
            ),
            kinds,
        )
        val guide = assembly.trace.segments.last { it.kind == SegmentKind.POST_HISTORY }
        assertEquals(StoryOptions.GUIDE, guide.text)
        assertEquals(PromptRoles.SYSTEM, assembly.messages.first().role)
        assertEquals(PromptRoles.USER, assembly.messages.last().role)
        assertEquals("在吗", assembly.messages.last().content)
    }

    @Test
    fun skipsEmptyCardFields() {
        val assembly = build(CharacterCard(name = "空白"), "你好", history = emptyList())

        assertEquals(listOf(SegmentKind.POST_HISTORY, SegmentKind.USER), assembly.trace.segments.map { it.kind })
        assertEquals(StoryOptions.GUIDE, assembly.trace.segments.first().text)
    }

    @Test
    fun traceRoundTripsThroughJson() {
        val assembly = build(sampleCard(), "在吗", worldBook = overBudgetBook(), contextTokens = 400)

        val restored = InjectionTrace.fromJson(assembly.trace.toJson())

        assertNotNull(restored)
        assertEquals(assembly.trace.segments.size, restored?.segments?.size)
        assertEquals(assembly.trace.totalTokens(), restored?.totalTokens())
        assertEquals(1, restored?.droppedSegments()?.size)
        assertFalse(restored?.droppedSegments()?.first()?.injected == true)
    }

    @Test
    fun estimatesTokensRoughly() {
        assertTrue(TokenEstimator.estimate("你好世界") >= 4)
        assertTrue(TokenEstimator.estimate("abcd") >= 1)
    }

    @Test
    fun rendersMacrosInCardFieldsAndUserInputButNotHistory() {
        val card = sampleCard().copy(description = "我是{{char}}，你是{{user}}。")
        val history = listOf(message(MessageRole.USER, "{{char}} 的旧消息"))

        val assembly = build(card, "你好，{{user}}", history = history)

        val persona = assembly.trace.segments.first { it.kind == SegmentKind.CHARACTER }
        assertTrue(persona.text.contains("我是林岚，你是旅人。"))
        // 历史消息不二次渲染：库里存的就是当时发出去的文本。
        assertEquals("{{char}} 的旧消息", assembly.trace.segments.first { it.kind == SegmentKind.HISTORY }.text)
        assertEquals("你好，旅人", assembly.messages.last().content)
    }

    @Test
    fun injectsWorldBookBeforeAndAfterCharacterDefinition() {
        val book =
            WorldBook(
                name = "旧书店设定",
                entries =
                    listOf(
                        WorldBookEntry(uid = 1, content = "书店的规矩。", keys = listOf("书店"), positionNumeric = 0),
                        WorldBookEntry(uid = 2, content = "雨夜的规矩。", keys = listOf("雨"), positionNumeric = 1),
                    ),
            )

        val assembly = build(sampleCard(), "今天下雨去书店", worldBook = book)

        val kinds = assembly.trace.segments.map { it.kind }
        assertEquals(SegmentKind.WORLD_BOOK, kinds[0])
        assertEquals(SegmentKind.CHARACTER, kinds[1])
        assertEquals(SegmentKind.WORLD_BOOK, kinds[2])
        val before = assembly.trace.segments[0]
        assertEquals("世界书", before.label)
        assertTrue(before.source.contains("旧书店设定"))
        assertTrue(before.source.contains("书店"))
        assertEquals("书店的规矩。", assembly.messages[0].content)
        assertEquals("雨夜的规矩。", assembly.messages[2].content)
    }

    @Test
    fun keepsOverBudgetEntriesInTraceOnly() {
        val assembly = build(sampleCard(), "在吗", worldBook = overBudgetBook(), contextTokens = 400)

        val dropped = assembly.trace.droppedSegments()
        assertEquals(1, dropped.size)
        assertFalse(dropped[0].injected)
        assertEquals(SegmentKind.WORLD_BOOK, dropped[0].kind)
        assertTrue(dropped[0].label.contains("超预算未注入"))
        // 没注入的条目不进消息，也不计入 token 合计。
        assertTrue(assembly.messages.none { it.content.contains("长") })
        assertEquals(assembly.trace.injectedSegments().sumOf { it.tokens }, assembly.trace.totalTokens())
    }

    @Test
    fun unsupportedPositionFallsBackToAfterCharacterWithNote() {
        val book =
            WorldBook(
                entries =
                    listOf(
                        WorldBookEntry(uid = 1, content = "深度插入的条目。", keys = listOf("雨"), positionNumeric = 4),
                    ),
            )

        val assembly = build(sampleCard(), "下雨了", worldBook = book)

        val kinds = assembly.trace.segments.map { it.kind }
        assertTrue(kinds.indexOf(SegmentKind.WORLD_BOOK) > kinds.indexOf(SegmentKind.CHARACTER))
        assertTrue(assembly.trace.segments.first { it.kind == SegmentKind.WORLD_BOOK }.label.contains("原位置 4"))
    }

    @Test
    fun rendersMacrosInWorldBookEntries() {
        val book =
            WorldBook(
                entries = listOf(WorldBookEntry(uid = 1, content = "{{char}} 的书店。", keys = listOf("书店"))),
            )

        val assembly = build(sampleCard(), "去书店", worldBook = book)

        assertTrue(assembly.messages.any { it.content == "林岚 的书店。" })
    }

    @Test
    fun scansCurrentInputAndSpeakerNames() {
        val book =
            WorldBook(
                entries =
                    listOf(
                        WorldBookEntry(uid = 1, content = "昵称命中。", keys = listOf(USER_NAME)),
                        WorldBookEntry(uid = 2, content = "输入命中。", keys = listOf("在吗")),
                    ),
            )

        val assembly = build(sampleCard(), "在吗", history = emptyList(), worldBook = book)

        assertEquals(2, assembly.trace.segments.count { it.kind == SegmentKind.WORLD_BOOK })
    }

    @Test
    fun constantEntryTriggersWithoutKeyword() {
        val book = WorldBook(entries = listOf(WorldBookEntry(uid = 1, content = "常驻设定。", constant = true)))

        val assembly = build(sampleCard(), "随便聊聊", worldBook = book)

        assertTrue(assembly.messages.any { it.content == "常驻设定。" })
        assertTrue(assembly.trace.segments.first { it.kind == SegmentKind.WORLD_BOOK }.source.contains("常驻"))
    }

    @Test
    fun emptyMemoryDoesNotChangeThePrompt() {
        val baseline = build(sampleCard(), "在吗")
        val enabled =
            PromptBuilder.build(
                PromptRequest(
                    card = sampleCard(),
                    history = history(),
                    userInput = "在吗",
                    macros = MacroContext.of(sampleCard(), USER_NAME),
                    memory = MemoryPrompt(enabled = true),
                ),
            )

        assertEquals(baseline.messages, enabled.messages)
    }

    @Test
    fun enabledFactIsInjectedBeforeHistory() {
        val assembly =
            PromptBuilder.build(
                PromptRequest(
                    card = sampleCard(),
                    history = history(),
                    userInput = "书店还开着吗",
                    macros = MacroContext.of(sampleCard(), USER_NAME),
                    memory =
                        MemoryPrompt(
                            enabled = true,
                            facts = listOf(KnownFact(1, "place", "店员", "书店", "店员在书店")),
                        ),
                ),
            )
        val kinds = assembly.trace.segments.map { it.kind }

        assertTrue(kinds.indexOf(SegmentKind.MEMORY) < kinds.indexOf(SegmentKind.HISTORY))
        assertTrue(assembly.messages.any { it.content.contains("店员在书店") })
    }

    private fun build(
        card: CharacterCard,
        userInput: String,
        history: List<MessageEntity> = history(),
        worldBook: WorldBook? = null,
        contextTokens: Int = 8192,
    ): PromptAssembly {
        return PromptBuilder.build(
            PromptRequest(
                card = card,
                history = history,
                userInput = userInput,
                macros = MacroContext.of(card, USER_NAME),
                worldBook = worldBook,
                contextTokens = contextTokens,
            ),
        )
    }

    /** 预算只够装下第一条：第二条超预算，溯源里要留一段但不能进消息。 */
    private fun overBudgetBook(): WorldBook {
        return WorldBook(
            entries =
                listOf(
                    WorldBookEntry(uid = 1, content = "短", keys = listOf("在吗"), insertionOrder = 200),
                    WorldBookEntry(uid = 2, content = "长".repeat(400), keys = listOf("在吗"), insertionOrder = 100),
                ),
        )
    }

    private fun sampleCard() =
        CharacterCard(
            name = "林岚",
            description = "旧书店的店员。",
            personality = "话少。",
            scenario = "深夜的旧书店。",
            systemPrompt = "保持简短。",
            exampleMessage = "「要买书，还是躲雨？」",
            postHistoryInstructions = "不要主动提问。",
        )

    private fun history() = listOf(message(MessageRole.USER, "你好"))

    private fun message(
        role: MessageRole,
        content: String,
    ): MessageEntity {
        return MessageEntity(
            id = 1,
            conversationId = 1,
            role = role.storageValue,
            content = content,
            createdAt = 0,
        )
    }

    private companion object {
        const val USER_NAME = "旅人"
    }
}
