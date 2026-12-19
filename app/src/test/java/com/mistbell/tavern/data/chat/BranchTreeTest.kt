package com.mistbell.tavern.data.chat

import com.mistbell.tavern.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消息树上的分叉怎么算。
 *
 * 树是这样：
 * 1 角色开场
 * ├─ 2 我：翻看旧账本 → 3 角色 → 4 我：进入森林 → 5 角色
 * └─ 6 我：留在店里 → 7 角色
 */
class BranchTreeTest {
    @Test
    fun pathWalksFromRootToLeaf() {
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), BranchTree.path(messages(), 5L).map { it.id })
        assertEquals(listOf(1L, 6L, 7L), BranchTree.path(messages(), 7L).map { it.id })
    }

    @Test
    fun aLeafThatIsNotStoredGivesNoPath() {
        assertTrue(BranchTree.path(messages(), 99L).isEmpty())
    }

    @Test
    fun aBrokenChainGivesNoPath() {
        val broken = listOf(message(1L, null), message(2L, 9L))

        assertTrue(BranchTree.path(broken, 2L).isEmpty())
    }

    @Test
    fun everyPlayerLineIsAReviewPoint() {
        val points = BranchTree.points(messages(), BranchTree.path(messages(), 5L))

        // 路径上的两句玩家话都能回看；角色回复没有兄弟就不列。
        assertEquals(listOf(2L, 4L), points.map { it.messageId })
        assertEquals(1L, points.first().forkId)
        assertTrue(points.all { it.canRechoose })
    }

    @Test
    fun theCurrentOptionIsMarked() {
        val point = BranchTree.points(messages(), BranchTree.path(messages(), 5L)).first()

        assertEquals(listOf(2L, 6L), point.options.map { it.messageId })
        assertTrue(point.options.first { it.messageId == 2L }.current)
        assertFalse(point.options.first { it.messageId == 6L }.current)
    }

    @Test
    fun aRegeneratedReplyIsAPointOfItsOwn() {
        val messages =
            listOf(
                message(1L, null, role = "assistant"),
                message(2L, 1L, role = "user"),
                message(3L, 2L, role = "assistant", content = "旧回复"),
                message(4L, 2L, role = "assistant", content = "新回复"),
            )

        val points = BranchTree.points(messages, BranchTree.path(messages, 4L))

        assertEquals(listOf(2L, 4L), points.map { it.messageId })
        assertFalse(points.first { it.messageId == 4L }.canRechoose)
    }

    @Test
    fun tipWalksToTheEndOfThatBranch() {
        assertEquals(7L, BranchTree.tip(messages(), 6L)?.id)
        assertEquals(5L, BranchTree.tip(messages(), 2L)?.id)
    }

    @Test
    fun previewDropsTheOptionsBlock() {
        val withOptions =
            message(
                8L,
                1L,
                role = "assistant",
                content = "雨夜书店。\n\n```mistbell-options\n- 我想再往前走走\n- 我回到店里\n```",
            )

        assertEquals("雨夜书店。", BranchTree.preview(withOptions))
    }

    private fun messages(): List<MessageEntity> =
        listOf(
            message(1L, null, role = "assistant", content = "「要买书，还是躲雨？」"),
            message(2L, 1L, role = "user", content = "翻看旧账本"),
            message(3L, 2L, role = "assistant", content = "林岚说，你比看起来更会走路。"),
            message(4L, 3L, role = "user", content = "进入森林"),
            message(5L, 4L, role = "assistant", content = "雨水顺着屋檐落下。"),
            message(6L, 1L, role = "user", content = "留在店里"),
            message(7L, 6L, role = "assistant", content = "灯下只有一页纸。"),
        )

    private fun message(
        id: Long,
        parentId: Long?,
        role: String = "user",
        content: String = id.toString(),
    ): MessageEntity =
        MessageEntity(
            id = id,
            conversationId = 1L,
            role = role,
            content = content,
            createdAt = id,
            parentId = parentId,
        )
}
