package com.mistbell.tavern.data.chat

import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 消息树上的分叉与兄弟分支。纯函数，不碰库。
 *
 * 树就是消息的 parent_id 链：同一个父节点下可以有好几个孩子，
 * 孩子就是在这个选择点上长出来的另一条路。原路一直留在库里，切回去还能接着走。
 */
object BranchTree {
    /**
     * 根到叶的路径。
     *
     * 叶节点不在库里、链断在中途、或者出现环，都给空列表：
     * 路径坏掉时界面不猜一条路出来，提示词与玩法都停下，不把几条分支折成一条。
     */
    fun path(
        messages: List<MessageEntity>,
        leafId: Long?,
    ): List<MessageEntity> {
        val byId = messages.associateBy { it.id }
        val chain = ArrayDeque<MessageEntity>()
        val seen = HashSet<Long>()
        var cursor = leafId?.let { byId[it] }
        var broken = cursor == null
        while (cursor != null && !broken) {
            broken = !seen.add(cursor.id)
            if (!broken) chain.addFirst(cursor)
            val parentId = cursor.parentId
            cursor =
                if (parentId == null) {
                    null
                } else {
                    byId[parentId].also { if (it == null) broken = true }
                }
        }
        return if (broken) emptyList() else chain.toList()
    }

    /**
     * 当前路径上能回看的地方。
     *
     * 玩家自己说过的每句话都是一个选择点：回到它之前就能改口，走另一条路。
     * 角色回复只有在有兄弟时才列出来：那是重新生成留下的岔口。
     * 一条直路上只有玩家自己的话，界面上不用摆一堆空的岔口。
     */
    fun points(
        messages: List<MessageEntity>,
        path: List<MessageEntity>,
    ): List<BranchPoint> {
        val groups = groups(messages)
        return path.mapNotNull { message ->
            val group = groups[message.parentId].orEmpty()
            val player = message.role == MessageRole.USER.storageValue
            if (!player && group.size < 2) {
                null
            } else {
                BranchPoint(
                    forkId = message.parentId,
                    messageId = message.id,
                    role = message.role,
                    preview = preview(message),
                    canRechoose = player && message.parentId != null,
                    options =
                        group.map { option ->
                            BranchOption(
                                messageId = option.id,
                                role = option.role,
                                preview = preview(option),
                                current = option.id == message.id,
                            )
                        },
                )
            }
        }
    }

    /**
     * 从这条消息往下走到分支末端。
     *
     * 切到另一条分支时，玩家要看的是那条路走完的样子，不是停在半路。
     * 子树自己也分叉时取最近的那条：刚走出来的那条路通常是玩家还惦记的。
     */
    fun tip(
        messages: List<MessageEntity>,
        messageId: Long,
    ): MessageEntity? {
        val groups = groups(messages)
        var cursor = messages.firstOrNull { it.id == messageId }
        var last = cursor
        val seen = HashSet<Long>()
        while (cursor != null && seen.add(cursor.id)) {
            last = cursor
            cursor = groups[cursor.id].orEmpty().lastOrNull()
        }
        return last
    }

    /** 一条消息的短摘要：去掉选项块，压成一行。 */
    fun preview(message: MessageEntity): String {
        val text = StoryOptions.spoken(message.role, message.content).replace(NEWLINES, " ").trim()
        return if (text.length <= LIMIT) text else text.take(LIMIT) + TAIL
    }

    /** 同一个父节点下的孩子，按 id 升序。 */
    private fun groups(messages: List<MessageEntity>): Map<Long?, List<MessageEntity>> {
        return messages
            .groupBy { it.parentId }
            .mapValues { (_, group) -> group.sortedBy { it.id } }
    }

    private const val LIMIT = 24
    private const val TAIL = "…"
    private val NEWLINES = Regex("\\s+")
}

/**
 * 路径上的一个分叉点。
 *
 * [forkId] 是分叉口的父消息：玩家的选择在这里分叉时，它是角色上一句话；
 * 模型回复在这里分叉时，它是玩家自己那句。回到 [forkId] 就能重新选一次。
 */
data class BranchPoint(
    val forkId: Long?,
    val messageId: Long,
    val role: String,
    val preview: String,
    /** 能不能回到这条之前重新说一次：玩家自己说的话可以。 */
    val canRechoose: Boolean,
    val options: List<BranchOption>,
)

/** 分叉点下的一条路。当前这条标记出来，别的可以切过去。 */
data class BranchOption(
    val messageId: Long,
    val role: String,
    val preview: String,
    val current: Boolean,
)
