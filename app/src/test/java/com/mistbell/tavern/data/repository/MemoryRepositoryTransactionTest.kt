package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.FactUpdate
import com.mistbell.tavern.data.memory.MemoryFact
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 作废和插入必须一起提交。
 *
 * 插入中途失败时，事务把已经标成作废的旧行也退回去。
 * 下一次再提交，旧行作废、新行在。JVM 假事务模拟 Room 在异常时回滚。
 */
class MemoryRepositoryTransactionTest {
    @Test
    fun interruptedInsertRollsBackTheSupersedeAndARetryCommitsBoth() =
        runTest {
            val dao = FakeMemoryDao()
            val repository = MemoryRepository(dao, clock = { NOW }, transactions = RollbackTransactions(dao))
            val oldId = dao.insert(row(objectText = "书店"))
            val update =
                FactUpdate(
                    supersedeIds = listOf(oldId),
                    inserts = listOf(fact(objectText = "茶馆")),
                )

            dao.failInsert = true
            val thrown = runCatching { repository.applyLifecycle(CONVERSATION, update) }.exceptionOrNull()

            assertEquals(INSERT_INTERRUPTED, thrown?.message)
            val rolledBack = dao.listByConversation(CONVERSATION)
            assertEquals(1, rolledBack.size)
            assertEquals(FactStatus.ACTIVE.storage(), rolledBack.single().status)

            dao.failInsert = false
            repository.applyLifecycle(CONVERSATION, update)
            val committed = dao.listByConversation(CONVERSATION)
            assertEquals(FactStatus.SUPERSEDED.storage(), committed.first { it.id == oldId }.status)
            assertEquals("茶馆", committed.single { it.status == FactStatus.ACTIVE.storage() }.objectText)
            assertEquals("茶馆", repository.listVisible(CONVERSATION).single().objectText)
        }

    @Test
    fun supersedeDoesNotRetireAFactLockedWhileTheSnapshotWasActive() =
        runTest {
            val dao = FakeMemoryDao()
            val repository = MemoryRepository(dao, clock = { NOW })
            val oldId = dao.insert(row(objectText = "书店"))
            dao.setStatus(oldId, FactStatus.LOCKED.storage(), NOW)

            repository.supersede(listOf(oldId))

            val stored = dao.listByConversation(CONVERSATION).single()
            assertEquals(FactStatus.LOCKED.storage(), stored.status)
            assertEquals(FactStatus.LOCKED, repository.listVisible(CONVERSATION).single().status)
        }

    private class FakeMemoryDao : MemoryDao {
        private val rows = mutableListOf<MemoryEntity>()
        private var nextId = 1L
        var failInsert = false

        fun snapshot(): List<MemoryEntity> = rows.map { it.copy() }

        fun restore(saved: List<MemoryEntity>) {
            rows.clear()
            rows += saved
        }

        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> {
            return rows.filter { it.conversationId == conversationId }.sortedBy { it.id }
        }

        override suspend fun insert(entity: MemoryEntity): Long {
            if (failInsert) error(INSERT_INTERRUPTED)
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(status = status, updatedAt = updatedAt)
        }

        override suspend fun setStatusIf(
            id: Long,
            status: String,
            requiredStatus: String,
            updatedAt: Long,
        ): Int {
            val index = rows.indexOfFirst { it.id == id && it.status == requiredStatus }
            if (index < 0) return 0
            rows[index] = rows[index].copy(status = status, updatedAt = updatedAt)
            return 1
        }
    }

    private class RollbackTransactions(
        private val dao: FakeMemoryDao,
    ) : TransactionRunner {
        override suspend fun <T> invoke(block: suspend () -> T): T {
            val saved = dao.snapshot()
            val result = runCatching { block() }
            val thrown = result.exceptionOrNull()
            if (thrown != null) {
                dao.restore(saved)
                throw thrown
            }
            return result.getOrThrow()
        }
    }

    private fun row(objectText: String): MemoryEntity =
        MemoryEntity(
            conversationId = CONVERSATION,
            subject = "我",
            relation = "works_at",
            objectText = objectText,
            memoryType = "works_at",
            status = FactStatus.ACTIVE.storage(),
            rawText = objectText,
            importance = IMPORTANCE,
            createdAt = NOW,
            updatedAt = NOW,
        )

    private fun fact(objectText: String): MemoryFact =
        MemoryFact(
            id = 0,
            subject = "我",
            relation = "works_at",
            objectText = objectText,
            type = "works_at",
            status = FactStatus.ACTIVE,
            sourceMessageId = null,
            rawText = objectText,
            importance = IMPORTANCE,
        )

    private companion object {
        const val CONVERSATION = 1L
        const val NOW = 5L
        const val IMPORTANCE = 1.0
        const val INSERT_INTERRUPTED = "插入中断"
    }
}
