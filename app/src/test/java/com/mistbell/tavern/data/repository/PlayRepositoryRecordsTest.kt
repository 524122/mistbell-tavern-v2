package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.PlayRecordKind
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.story.BuiltInStories
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 路径事实的读口。
 *
 * 故事记录读的是活跃路径上的事实：另一条分支的行动与状态变化不能漏过来，
 * 顺序按路径位置排，同一处按行 id 排。
 */
class PlayRepositoryRecordsTest {
    private val dao = FakePlayDao()
    private val paths = FakePaths()
    private val repository = PlayRepository(dao, paths, ImmediateTransactions, BuiltInStories)

    @Test
    fun recordsFollowTheActivePathAndSkipOtherBranches() =
        runTest {
            paths.path = listOf(1, 2)
            dao.insert(entry(kind = "cell", path = "vigor", value = "75", anchor = 2))
            dao.insert(entry(kind = "action", path = "bookstore.look_ledger", value = "已发现线索", anchor = 2))
            dao.insert(entry(kind = "cell", path = "vigor", value = "60", anchor = 3))

            val records = repository.read(CONVERSATION).records

            assertEquals(2, records.size)
            assertEquals(PlayRecordKind.CELL, records[0].kind)
            assertEquals("75", records[0].value)
            assertEquals(PlayRecordKind.ACTION, records[1].kind)
            assertEquals("bookstore.look_ledger", records[1].path)
        }

    @Test
    fun recordsAtTheRootBelongToEveryBranch() =
        runTest {
            paths.path = listOf(1, 3)
            dao.insert(entry(kind = "cell", path = "vigor", value = "80", anchor = null))

            val records = repository.read(CONVERSATION).records

            assertEquals(1, records.size)
            assertEquals("80", records.single().value)
        }

    @Test
    fun recordsAreOrderedByPathThenById() =
        runTest {
            paths.path = listOf(1, 2, 4)
            dao.insert(entry(kind = "cell", path = "vigor", value = "75", anchor = 4))
            dao.insert(entry(kind = "cell", path = "clue_bell", value = "true", anchor = 2))
            dao.insert(entry(kind = "cell", path = "tracks_visible", value = "false", anchor = 2))

            val recorded = repository.read(CONVERSATION).records.map { it.path }

            assertEquals(listOf("clue_bell", "tracks_visible", "vigor"), recorded)
        }

    /**
     * 路径定不下来时只留会话根上的事实。
     *
     * 别的分支的行不进这一条路：路径坏了就停，不猜。
     */
    @Test
    fun aBrokenPathKeepsOnlyTheRootFacts() =
        runTest {
            paths.path = null
            dao.insert(entry(kind = "cell", path = "vigor", value = "80", anchor = null))
            dao.insert(entry(kind = "cell", path = "vigor", value = "75", anchor = 2))

            val records = repository.read(CONVERSATION).records

            assertEquals(1, records.size)
            assertEquals("80", records.single().value)
        }

    @Test
    fun aConversationWithoutPlayRowsHasNoRecords() =
        runTest {
            assertTrue(repository.read(CONVERSATION).records.isEmpty())
        }

    private fun entry(
        kind: String,
        path: String,
        value: String,
        anchor: Long?,
    ) = PlayEntryEntity(
        conversationId = CONVERSATION,
        kind = kind,
        path = path,
        valueText = value,
        writer = "RULE",
        reason = "测试",
        turnId = NOW,
        locked = false,
        retired = false,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = 1,
        updatedAt = NOW,
        pendingPrompt = false,
        anchorMessageId = anchor,
    )

    private class FakePlayDao : PlayDao {
        private val entries = mutableListOf<PlayEntryEntity>()
        private var nextId = 1L

        override suspend fun list(conversationId: Long): List<PlayEntryEntity> =
            entries.filter { it.conversationId == conversationId }.sortedBy { it.id }

        override suspend fun insert(entity: PlayEntryEntity): Long {
            val id = nextId
            nextId += 1
            entries += entity.copy(id = id)
            return id
        }

        override suspend fun storyBinding(conversationId: Long): StoryBindingEntity? = null

        override suspend fun bindStory(entity: StoryBindingEntity): Long = -1L
    }

    private class FakePaths : PlayPathSource {
        var path: List<Long>? = emptyList()

        override suspend fun activePathIds(conversationId: Long): List<Long>? = path

        override suspend fun activeLeafId(conversationId: Long): Long? = path?.lastOrNull()
    }

    private companion object {
        const val CONVERSATION = 1L
        const val NOW = 100L
    }
}
