package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.repository.KIND_ACK
import com.mistbell.tavern.data.repository.KIND_CHECK

/**
 * 备份内容自洽性检查。
 *
 * 为什么要在写库前查：备份可以来自别的设备、别的版本，甚至是手工改过的文件。
 * 引用断了的备份写进库里，会留下「会话有消息但没有上一句」「判定挂在别的会话上」这种脏状态，
 * 之后每读一次都要特殊处理。宁可整份拒绝，也不写半份。
 */
internal object BackupValidator {
    /**
     * 内容自洽就安静返回；有毛病就抛 [BackupFormatException]。
     */
    fun validate(payload: BackupPayload) {
        val problem =
            validateConversations(payload)
                ?: validateMessages(payload)
                ?: validateRecords(payload)
        if (problem != null) {
            throw BackupFormatException(BackupFailure.INVALID_CONTENT, problem)
        }
    }

    private fun validateConversations(payload: BackupPayload): String? {
        val characterIds = payload.characters.mapTo(mutableSetOf()) { it.id }
        val messageById = payload.messages.associateBy { it.id }
        var problem: String? = null
        for (conversation in payload.conversations) {
            val leaf = conversation.activeLeafMessageId
            val leafMessage = leaf?.let { messageById[it] }
            problem =
                when {
                    conversation.characterId !in characterIds ->
                        "会话 " + conversation.id + " 指向不存在的角色"

                    leaf != null && leafMessage == null ->
                        "会话 " + conversation.id + " 的当前回复不在备份里"

                    leafMessage != null && leafMessage.conversationId != conversation.id ->
                        "会话 " + conversation.id + " 的当前回复在别的会话里"

                    else -> null
                }
            if (problem != null) break
        }
        return problem
    }

    private fun validateMessages(payload: BackupPayload): String? {
        val conversationIds = payload.conversations.mapTo(mutableSetOf()) { it.id }
        val messageById = payload.messages.associateBy { it.id }
        var problem: String? = null
        for (message in payload.messages) {
            val parentId = message.parentId
            val parent = parentId?.let { messageById[it] }
            problem =
                when {
                    message.conversationId !in conversationIds ->
                        "消息 " + message.id + " 指向不存在的会话"

                    parentId != null && parent == null ->
                        "消息 " + message.id + " 的上一句不在备份里"

                    parent != null && parent.conversationId != message.conversationId ->
                        "消息 " + message.id + " 的上一句在别的会话里"

                    else -> null
                }
            if (problem != null) break
        }
        return problem
    }

    private fun validateRecords(payload: BackupPayload): String? {
        val conversationIds = payload.conversations.mapTo(mutableSetOf()) { it.id }
        val bookIds = payload.worldBooks.mapTo(mutableSetOf()) { it.id }
        return missingConversation(conversationIds, payload.memories.map { it.id to it.conversationId }, "记忆")
            ?: missingConversation(conversationIds, payload.playEntries.map { it.id to it.conversationId }, "玩法记录")
            ?: missingStoryBinding(payload, conversationIds)
            ?: missingBinding(payload, conversationIds, bookIds)
            ?: missingConversation(conversationIds, payload.ledgers.map { it.id to it.conversationId }, "账本")
            ?: missingAckCheck(payload)
    }

    /**
     * 找挂在别的会话上的行。
     *
     * [rows] 是「行 id 到会话 id」的对应，报错时说得出是哪一行出的问题。
     */
    private fun missingConversation(
        conversationIds: Set<Long>,
        rows: List<Pair<Long, Long>>,
        label: String,
    ): String? {
        for ((id, conversationId) in rows) {
            if (conversationId !in conversationIds) return label + " " + id + " 指向不存在的会话"
        }
        return null
    }

    private fun missingStoryBinding(
        payload: BackupPayload,
        conversationIds: Set<Long>,
    ): String? {
        for (binding in payload.storyBindings) {
            if (binding.conversationId !in conversationIds) return "场景绑定指向不存在的会话"
        }
        return null
    }

    private fun missingBinding(
        payload: BackupPayload,
        conversationIds: Set<Long>,
        bookIds: Set<Long>,
    ): String? {
        var problem: String? = null
        for (binding in payload.bindings) {
            problem =
                when {
                    binding.conversationId !in conversationIds -> "资料绑定指向不存在的会话"
                    binding.kind == KIND_WORLD_BOOK && binding.refId !in bookIds ->
                        "资料绑定指向不存在的世界书"

                    else -> null
                }
            if (problem != null) break
        }
        return problem
    }

    /**
     * 确认行指向的判定要在备份里。
     *
     * 「已经叙述过」这行存的 path 就是判定的 id。判定不在备份里，
     * 恢复出来的是一条指向空气的确认，那个判定会被再叙述一次。
     */
    private fun missingAckCheck(payload: BackupPayload): String? {
        val checks =
            payload.playEntries
                .filter { it.kind == KIND_CHECK }
                .mapTo(mutableSetOf()) { it.id }
        for (entry in payload.playEntries) {
            if (entry.kind != KIND_ACK) continue
            val checkId = entry.path.toLongOrNull()
            if (checkId == null || checkId !in checks) return "确认行指向不存在的判定"
        }
        return null
    }

    private const val KIND_WORLD_BOOK = "world_book"
}
