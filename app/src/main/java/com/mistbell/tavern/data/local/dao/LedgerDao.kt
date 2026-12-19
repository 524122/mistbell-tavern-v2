package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.LedgerEntity

@Dao
interface LedgerDao {
    @Insert
    suspend fun insert(entity: LedgerEntity): Long

    @Query(
        "SELECT * FROM ledgers WHERE conversation_id = :conversationId AND phase = :phase " +
            "ORDER BY id DESC LIMIT 1",
    )
    suspend fun latest(
        conversationId: Long,
        phase: String,
    ): LedgerEntity?

    /** 全部账本。导出备份时用。 */
    @Query("SELECT * FROM ledgers ORDER BY id ASC")
    suspend fun listAll(): List<LedgerEntity>
}
