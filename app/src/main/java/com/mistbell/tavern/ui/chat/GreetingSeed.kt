package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.MacroRenderer
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.insertIfEmpty

/**
 * 把角色卡的开场白写成会话的第一句。
 *
 * 空会话才写。已经有消息就不动：开场白是当时的第一句，后来改卡不能改写已经开始的对话。
 * 宏要等确认会话是空的之后再渲染。历史消息不再走宏，库里必须是当时渲染过的文本。
 * 渲染后仍是空白就不写，聊天页继续显示「还没有对话」。
 * 叶节点已经指着一条消息时，对话开始过，不再查库，也不渲染。
 * 叶节点为空仍要再确认一次：旧会话可以没有叶节点，不能把它们当成空对话。
 * 确认用 EXISTS，不读正文和溯源。确认和写入在同一个数据库事务里，不同会话不用互相等待。
 */
object GreetingSeed {
    suspend fun place(
        chat: ChatRepository,
        conversationId: Long,
        card: CharacterCard,
        userName: String,
        alreadyStarted: Boolean = false,
    ): Long? {
        if (alreadyStarted) return null
        return chat.insertIfEmpty(conversationId, MessageRole.ASSISTANT) {
            MacroRenderer.render(card.firstMessage, MacroContext.of(card, userName))
        }
    }
}
