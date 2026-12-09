package com.mistbell.tavern.data.memory

import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole

/**
 * 每满 3 条用户消息，抽出这一批（含中间的回复）。
 *
 * 不满 3 条返回空。调用方据此决定要不要发抽取，而不是每轮都打模型。
 */
object ExtractBatch {
    const val EVERY = 3

    fun latest(messages: List<MessageEntity>): List<MessageEntity>? {
        val userIndexes =
            messages.mapIndexedNotNull { index, message ->
                if (message.role == MessageRole.USER.storageValue) index else null
            }
        if (userIndexes.isEmpty() || userIndexes.size % EVERY != 0) return null
        val start = userIndexes[userIndexes.size - EVERY]
        return messages.subList(start, messages.size).toList()
    }
}
