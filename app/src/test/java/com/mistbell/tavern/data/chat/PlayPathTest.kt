package com.mistbell.tavern.data.chat

import com.mistbell.tavern.capability.scene.PlayEventKind
import com.mistbell.tavern.capability.scene.PlayFold
import com.mistbell.tavern.capability.scene.PlayLogEvent
import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 玩法路径分得清旧的一条直线和坏掉的消息树。定不下来时折叠不能把两条分支加在一起。 */
class PlayPathTest {
    @Test
    fun noMessagesYetIsAnEmptyPathNotABrokenOne() {
        assertEquals(emptyList<Long>(), PlayPath.ids(emptyList(), null))
        assertNull(PlayPath.ids(emptyList(), 99))
    }

    @Test
    fun nullLeafOnASingleChainIsTheLegacyLine() {
        val messages = listOf(message(1, null), message(2, 1))

        assertEquals(listOf(1L, 2L), PlayPath.ids(messages, null))
    }

    @Test
    fun knownLeafFollowsThatBranch() {
        val messages = listOf(message(1, null), message(2, 1), message(3, 1))

        assertEquals(listOf(1L, 2L), PlayPath.ids(messages, 2))
    }

    @Test
    fun missingLeafOnAForkKeepsOnlyRootState() {
        val messages = listOf(message(1, null), message(2, 1), message(3, 1))
        assertNull(PlayPath.ids(messages, null))
        val path = PlayPath.ids(messages, 99)

        assertNull(path)
        val folded =
            PlayFold.foldRootOnly(
                listOf(
                    event(1, null, "coin", "5"),
                    event(2, 2, "vigor", "70"),
                    event(3, 3, "vigor", "90"),
                ),
            )

        assertEquals("coin", folded.cells.single().path)
        assertEquals("5", folded.cells.single().value)
        assertEquals(PlayFold.CONFLICT_PATH, folded.conflict)
        assertNull(folded.sceneId)
    }

    @Test
    fun brokenParentAndCycleAreNotAPath() {
        assertNull(PlayPath.ids(listOf(message(2, 999)), 2))
        assertNull(PlayPath.ids(listOf(message(1, 2), message(2, 1)), 1))
        assertNull(PlayPath.ids(listOf(message(1, null), message(2, 3), message(3, 2)), null))
    }

    private fun event(
        id: Long,
        anchor: Long?,
        path: String,
        value: String,
    ) = PlayLogEvent(id, PlayEventKind.CELL, anchor, path, value)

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
