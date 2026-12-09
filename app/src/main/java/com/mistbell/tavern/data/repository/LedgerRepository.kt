package com.mistbell.tavern.data.repository

import com.mistbell.tavern.core.Ledger
import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.prompt.LedgerJson

/** 账本落库。读不出来就当没有，面板再退回消息上的旧溯源。 */
class LedgerRepository(private val dao: LedgerDao) {
    suspend fun save(
        conversationId: Long,
        turnId: Long,
        ledger: Ledger,
        variantMessageId: Long?,
        createdAt: Long,
    ) {
        dao.insert(
            LedgerEntity(
                conversationId = conversationId,
                turnId = turnId,
                phase = ledger.phase.name,
                variantMessageId = variantMessageId,
                schemaVersion = ledger.schema,
                ledgerJson = LedgerJson.encode(ledger),
                digest = ledger.digest,
                createdAt = createdAt,
            ),
        )
    }

    suspend fun latest(
        conversationId: Long,
        phase: Phase,
    ): Ledger? {
        val entity = dao.latest(conversationId, phase.name) ?: return null
        return LedgerJson.decode(entity.ledgerJson)
    }
}
