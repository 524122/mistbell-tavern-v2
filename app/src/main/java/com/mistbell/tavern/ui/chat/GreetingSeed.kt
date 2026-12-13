package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.MacroRenderer
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.hasMessage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 把角色卡的开场白写成会话的第一句。
 *
 * 空会话才写。已经有消息就不动：开场白是当时的第一句，后来改卡不能改写已经开始的对话。
 * 宏在写入前渲染。历史消息不再走宏，库里必须是当时渲染过的文本。
 * 渲染后仍是空白就不写，聊天页继续显示「还没有对话」。
 * 叶节点已经指着一条消息时，对话开始过，不再查库。
 * 叶节点为空仍要再确认一次：旧会话可以没有叶节点，不能把它们当成空对话。
 * 这次确认只取一条消息 id，不把整段历史的正文和溯源读进内存。
 * 检查和写入共用一把锁：打开页面重入时，后一次能看见前一次写下的那句，不会写成两条。
 */
object GreetingSeed {
    private val gate = Mutex()

    suspend fun place(
        chat: ChatRepository,
        conversationId: Long,
        card: CharacterCard,
        userName: String,
        alreadyStarted: Boolean = false,
    ): Long? {
        val text = MacroRenderer.render(card.firstMessage, MacroContext.of(card, userName)).trim()
        if (text.isEmpty() || alreadyStarted) return null
        return gate.withLock {
            if (chat.hasMessage(conversationId)) {
                null
            } else {
                chat.appendMessage(conversationId, MessageRole.ASSISTANT, text)
            }
        }
    }
}
