package com.mistbell.tavern.data.chat

import com.mistbell.tavern.data.local.entity.MessageEntity

/**
 * 玩法折叠用的消息路径。和 [ActivePath] 分开，是因为提示词历史在叶节点坏掉时仍要有东西可读，
 * 玩法状态却不能把几条分支折进同一次。
 *
 * 返回空列表：还没有消息，故事可以按初始场景开始。
 * 返回一条链：叶节点沿父节点走到了根，或者叶节点为空且整表是一条连通的旧线性会话。
 * 返回 null：叶节点丢失、父节点缺失、出现环，或空叶下面并不连通。调用方停止场景推导。
 */
object PlayPath {
    fun ids(
        messages: List<MessageEntity>,
        leafId: Long?,
    ): List<Long>? {
        val byId = messages.associateBy { it.id }
        return when {
            messages.isEmpty() && leafId == null -> emptyList()
            leafId != null -> walkToRoot(byId, leafId)
            else -> legacyLine(messages, byId)
        }
    }

    /** 从叶沿父节点走到根。中途缺父节点或再次走到同一条消息，这条路径不能用。 */
    private fun walkToRoot(
        byId: Map<Long, MessageEntity>,
        leafId: Long,
    ): List<Long>? {
        val chain = ArrayDeque<Long>()
        val seen = HashSet<Long>()
        var cursor: MessageEntity? = byId[leafId]
        var broken = cursor == null
        while (cursor != null && !broken) {
            broken = !seen.add(cursor.id)
            if (!broken) chain.addFirst(cursor.id)
            val parentId = cursor.parentId
            cursor =
                when {
                    broken || parentId == null -> null
                    else -> byId[parentId].also { if (it == null) broken = true }
                }
        }
        return if (broken) null else chain.toList()
    }

    /**
     * 叶节点为空时，只有整表从唯一的根连通成一条链，才当成升级前的线性会话。
     * 分叉、断链、环，或根走不到的节点，都不是这条旧会话。
     */
    private fun legacyLine(
        messages: List<MessageEntity>,
        byId: Map<Long, MessageEntity>,
    ): List<Long>? {
        val brokenParent = messages.any { message -> message.parentId != null && byId[message.parentId] == null }
        val children = HashMap<Long, MutableList<Long>>()
        val roots = mutableListOf<MessageEntity>()
        messages.forEach { message ->
            val parent = message.parentId
            if (parent == null) {
                roots += message
            } else {
                children.getOrPut(parent) { mutableListOf() }.add(message.id)
            }
        }
        val forked = roots.size != 1 || children.values.any { it.size > 1 }
        val chain = mutableListOf<Long>()
        val seen = HashSet<Long>()
        var cursor: MessageEntity? = roots.firstOrNull()
        var cycle = false
        while (cursor != null && !cycle) {
            cycle = !seen.add(cursor.id)
            if (!cycle) chain += cursor.id
            val next = children[cursor.id].orEmpty()
            cursor = if (cycle || next.isEmpty()) null else byId[next[0]]
        }
        val whole = !brokenParent && !forked && !cycle && chain.size == messages.size
        return if (whole) chain else null
    }
}
