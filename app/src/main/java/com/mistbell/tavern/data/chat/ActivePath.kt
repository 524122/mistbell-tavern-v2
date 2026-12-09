package com.mistbell.tavern.data.chat

import com.mistbell.tavern.data.local.entity.MessageEntity

/**
 * 从叶节点沿着 parent_id 走回第一句。
 *
 * 叶节点为空，或指到一条已经不在的消息时，退回整表顺序。
 * 升级上来的旧会话在迁移里会补上链和叶，正常路径和整表顺序相同。
 * 环只可能来自写坏的数据，见到就停，避免提示词装配死循环。
 */
object ActivePath {
    fun of(
        messages: List<MessageEntity>,
        leafId: Long?,
    ): List<MessageEntity> {
        val byId = messages.associateBy { it.id }
        if (leafId == null || byId[leafId] == null) return messages
        val chain = ArrayDeque<MessageEntity>()
        val seen = HashSet<Long>()
        var cursor: Long? = leafId
        while (cursor != null && seen.add(cursor)) {
            val message = byId[cursor] ?: break
            chain.addFirst(message)
            cursor = message.parentId
        }
        return chain.toList()
    }
}
