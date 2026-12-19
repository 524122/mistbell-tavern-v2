package com.mistbell.tavern.data.repository

/**
 * 把活跃叶移到这条消息上。
 *
 * 切到另一条分支、回到某个选择点之前，都走这里。原路留在库里，不删任何消息。
 * 目标不是这条会话里的消息时不动叶节点：叶节点指向别的会话的树，
 * 提示词就会接到不相干的对话上。
 *
 * 单独放一个文件：ChatRepository 的函数数已经在阈值边上。
 */
internal suspend fun ChatRepository.setActiveLeaf(
    conversationId: Long,
    messageId: Long,
): Boolean =
    transactions {
        val target = messageDao.listByConversation(conversationId).firstOrNull { it.id == messageId }
        if (target == null) {
            false
        } else {
            conversationDao.setLeaf(conversationId, target.id, System.currentTimeMillis())
            true
        }
    }
