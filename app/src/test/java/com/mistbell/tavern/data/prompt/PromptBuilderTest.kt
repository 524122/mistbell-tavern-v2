package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示词装配的回归：顺序要对，溯源要能存能读。
 */
class PromptBuilderTest {
    @Test
    fun assemblesSegmentsInOrder() {
        val assembly = PromptBuilder.build(sampleCard(), history(), "在吗")

        val kinds = assembly.trace.segments.map { it.kind }

        assertEquals(
            listOf(
                SegmentKind.CHARACTER,
                SegmentKind.SYSTEM,
                SegmentKind.EXAMPLE,
                SegmentKind.HISTORY,
                SegmentKind.POST_HISTORY,
                SegmentKind.USER,
            ),
            kinds,
        )
        assertEquals(PromptRoles.SYSTEM, assembly.messages.first().role)
        assertEquals(PromptRoles.USER, assembly.messages.last().role)
        assertEquals("在吗", assembly.messages.last().content)
    }

    @Test
    fun skipsEmptyCardFields() {
        val assembly = PromptBuilder.build(CharacterCard(name = "空白"), emptyList(), "你好")

        assertEquals(listOf(SegmentKind.USER), assembly.trace.segments.map { it.kind })
    }

    @Test
    fun traceRoundTripsThroughJson() {
        val assembly = PromptBuilder.build(sampleCard(), history(), "在吗")

        val restored = InjectionTrace.fromJson(assembly.trace.toJson())

        assertNotNull(restored)
        assertEquals(assembly.trace.segments.size, restored?.segments?.size)
        assertEquals(assembly.trace.totalTokens(), restored?.totalTokens())
    }

    @Test
    fun estimatesTokensRoughly() {
        assertTrue(TokenEstimator.estimate("你好世界") >= 4)
        assertTrue(TokenEstimator.estimate("abcd") >= 1)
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

    private fun history() =
        listOf(
            MessageEntity(
                id = 1,
                conversationId = 1,
                role = "user",
                content = "你好",
                createdAt = 0,
            ),
        )
}
