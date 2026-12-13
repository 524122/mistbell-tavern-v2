package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.FactUpdate
import com.mistbell.tavern.data.memory.MemoryFact

/**
 * 会话事实。选择和作废规则不在这里，这里只负责读写。
 *
 * 作废和插入放在同一个事务里。进程在提交前被杀掉时，SQLite 丢掉未提交的写入，
 * 不会留下「旧事实已经失效、新事实还没写上」的空洞。
 */
class MemoryRepository(
    private val dao: MemoryDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val transactions: TransactionRunner = ImmediateTransactions,
) {
    suspend fun listAll(conversationId: Long): List<MemoryFact> {
        return dao.listByConversation(conversationId).map { toFact(it) }
    }

    suspend fun listVisible(conversationId: Long): List<MemoryFact> {
        return listAll(conversationId).filter { it.status != FactStatus.SUPERSEDED }
    }

    suspend fun applyLifecycle(
        conversationId: Long,
        update: FactUpdate,
    ) {
        val now = clock()
        transactions {
            supersede(update.supersedeIds, now)
            update.inserts.forEach { fact -> dao.insert(toEntity(conversationId, fact, now)) }
        }
    }

    suspend fun supersede(ids: List<Long>) {
        val now = clock()
        transactions { supersede(ids, now) }
    }

    suspend fun setStatus(
        id: Long,
        status: FactStatus,
    ) {
        dao.setStatus(id, status.storage(), clock())
    }

    /**
     * 只作废仍是 active 的行。
     *
     * 调用方拿着的是抽取开始时的快照。等待期间玩家可能已经锁上，
     * 按 id 改状态会把锁拆掉。锁上的行这里改不到，新事实照常插入。
     */
    private suspend fun supersede(
        ids: List<Long>,
        now: Long,
    ) {
        val superseded = FactStatus.SUPERSEDED.storage()
        val active = FactStatus.ACTIVE.storage()
        ids.distinct().forEach { id -> dao.setStatusIf(id, superseded, active, now) }
    }

    private fun toFact(entity: MemoryEntity): MemoryFact =
        MemoryFact(
            id = entity.id,
            subject = entity.subject,
            relation = entity.relation,
            objectText = entity.objectText,
            type = entity.memoryType,
            status = FactStatus.fromStorage(entity.status),
            sourceMessageId = entity.sourceMessageId,
            rawText = entity.rawText,
            importance = entity.importance,
        )

    private fun toEntity(
        conversationId: Long,
        fact: MemoryFact,
        now: Long,
    ): MemoryEntity =
        MemoryEntity(
            conversationId = conversationId,
            subject = fact.subject,
            relation = fact.relation,
            objectText = fact.objectText,
            memoryType = fact.type,
            status = fact.status.storage(),
            sourceMessageId = fact.sourceMessageId,
            rawText = fact.rawText,
            importance = fact.importance,
            createdAt = now,
            updatedAt = now,
        )
}
