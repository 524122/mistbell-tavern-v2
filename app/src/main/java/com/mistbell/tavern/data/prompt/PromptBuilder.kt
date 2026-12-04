package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole

/**
 * 装配一次对话的提示词，并记录注入溯源。
 *
 * 顺序按酒馆的语义来：
 * 角色设定与系统提示在最前，示例消息跟在其后，历史消息居中，
 * post_history_instructions 落在历史之后（酒馆就是这个位置），
 * 最后是本轮输入。
 */
object PromptBuilder {
    fun build(
        card: CharacterCard,
        history: List<MessageEntity>,
        userInput: String,
    ): PromptAssembly {
        val collector = Collector()
        val cardSource = "角色卡：" + card.name

        val persona = joinNonBlank(card.description, card.personality, card.scenario)
        if (persona.isNotBlank()) {
            collector.add("角色设定", cardSource, SegmentKind.CHARACTER, persona, PromptRoles.SYSTEM)
        }
        if (card.systemPrompt.isNotBlank()) {
            collector.add("系统提示", cardSource, SegmentKind.SYSTEM, card.systemPrompt, PromptRoles.SYSTEM)
        }
        if (card.exampleMessage.isNotBlank()) {
            collector.add("对话示例", cardSource, SegmentKind.EXAMPLE, card.exampleMessage, PromptRoles.SYSTEM)
        }

        history.forEach { message ->
            collector.add("历史消息", "会话记录", SegmentKind.HISTORY, message.content, roleOf(message.role))
        }

        if (card.postHistoryInstructions.isNotBlank()) {
            collector.add(
                "后置指令",
                cardSource,
                SegmentKind.POST_HISTORY,
                card.postHistoryInstructions,
                PromptRoles.SYSTEM,
            )
        }

        if (userInput.isNotBlank()) {
            collector.add("本轮输入", "用户", SegmentKind.USER, userInput, PromptRoles.USER)
        }

        return PromptAssembly(collector.messages, InjectionTrace(collector.segments))
    }

    private fun roleOf(stored: String): String =
        when (MessageRole.fromStorage(stored)) {
            MessageRole.ASSISTANT -> PromptRoles.ASSISTANT
            MessageRole.SYSTEM -> PromptRoles.SYSTEM
            MessageRole.USER -> PromptRoles.USER
        }

    private fun joinNonBlank(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString("\n\n")

    private class Collector {
        val segments = mutableListOf<PromptSegment>()
        val messages = mutableListOf<PromptMessage>()

        fun add(
            label: String,
            source: String,
            kind: SegmentKind,
            text: String,
            role: String,
        ) {
            val segment =
                PromptSegment(
                    label = label,
                    source = source,
                    kind = kind,
                    text = text,
                    tokens = TokenEstimator.estimate(text),
                )
            segments += segment
            messages += PromptMessage(role = role, content = text)
        }
    }
}

/**
 * 一次装配的结果：给模型的消息 + 给人看的溯源。
 */
data class PromptAssembly(
    val messages: List<PromptMessage>,
    val trace: InjectionTrace,
)
