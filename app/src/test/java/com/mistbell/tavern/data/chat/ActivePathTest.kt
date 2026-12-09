package com.mistbell.tavern.data.chat

import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 活跃路径按 parent 往回走。叶节点空着或指丢了，就退回原来的整表顺序。 */
class ActivePathTest {
    @Test
    fun nullLeafKeepsTheStoredOrder() {
        val messages = listOf(message(1, null), message(2, 1))

        assertEquals(listOf(1L, 2L), ActivePath.of(messages, null).map { it.id })
    }

    @Test
    fun walksParentsFromTheLeaf() {
        val messages = listOf(message(1, null), message(2, 1), message(3, 2))

        assertEquals(listOf(1L, 2L, 3L), ActivePath.of(messages, 3).map { it.id })
    }

    @Test
    fun danglingLeafFallsBackToTheFullList() {
        val messages = listOf(message(1, null))

        assertEquals(listOf(1L), ActivePath.of(messages, 9).map { it.id })
    }

    @Test
    fun cycleStops() {
        val messages = listOf(message(1, 2), message(2, 1))

        assertEquals(2, ActivePath.of(messages, 1).size)
    }

    private fun message(
        id: Long,
        parentId: Long?,
    ): MessageEntity =
        MessageEntity(
            id = id,
            conversationId = 1,
            role = "user",
            content = id.toString(),
            createdAt = id,
            parentId = parentId,
        )
}
