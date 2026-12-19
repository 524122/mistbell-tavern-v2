package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 用手写假 DAO 做纯 JVM 回归（旧仓库验证过的做法）：
 * 不需要 Android 运行时，也不需要 Robolectric。
 */
class WorldBookRepositoryTest {
    private class FakeWorldBookDao : WorldBookDao {
        private val rows = mutableListOf<WorldBookEntity>()
        private var nextId = 1L

        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? {
            return rows.firstOrNull { it.characterId == characterId }
        }

        override suspend fun getById(id: Long): WorldBookEntity? = rows.firstOrNull { it.id == id }

        override suspend fun upsert(entity: WorldBookEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun deleteByCharacter(characterId: Long) {
            rows.removeAll { it.characterId == characterId }
        }

        fun rowCount(): Int = rows.size

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    @Test
    fun returnsNullWhenNoBook() =
        runTest {
            val repository = WorldBookRepository(FakeWorldBookDao())

            assertNull(repository.getForCharacter(1))
        }

    @Test
    fun roundTripsBookThroughCanonicalJson() =
        runTest {
            val repository = WorldBookRepository(FakeWorldBookDao())

            repository.replaceForCharacter(1, sampleBook())

            assertEquals(sampleBook(), repository.getForCharacter(1))
        }

    @Test
    fun replaceOverwritesAndKeepsSingleRow() =
        runTest {
            val dao = FakeWorldBookDao()
            val repository = WorldBookRepository(dao)

            repository.replaceForCharacter(1, sampleBook())
            repository.replaceForCharacter(1, sampleBook().copy(name = "改过的书"))

            assertEquals("改过的书", repository.getForCharacter(1)?.name)
            assertEquals(1, dao.rowCount())
        }

    @Test
    fun replaceWithNullRemovesBook() =
        runTest {
            val dao = FakeWorldBookDao()
            val repository = WorldBookRepository(dao)

            repository.replaceForCharacter(1, sampleBook())
            repository.replaceForCharacter(1, null)

            assertNull(repository.getForCharacter(1))
            assertEquals(0, dao.rowCount())
        }

    @Test
    fun ensureKeepsExistingBook() =
        runTest {
            val dao = FakeWorldBookDao()
            val repository = WorldBookRepository(dao)

            repository.ensureForCharacter(1, sampleBook())
            repository.ensureForCharacter(1, sampleBook().copy(name = "后来的书"))

            assertEquals(sampleBook(), repository.getForCharacter(1))
            assertEquals(1, dao.rowCount())
        }

    private fun sampleBook() =
        WorldBook(
            name = "旧书店设定",
            entries =
                listOf(
                    WorldBookEntry(
                        uid = 11,
                        comment = "书店的规矩",
                        content = "旧书店只在深夜开门。",
                        keys = listOf("书店"),
                        insertionOrder = 100,
                        positionNumeric = 1,
                        probability = 0.75,
                    ),
                ),
        )
}
