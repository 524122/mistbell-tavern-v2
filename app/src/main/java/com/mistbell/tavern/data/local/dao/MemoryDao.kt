package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.MemoryEntity

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories WHERE conversation_id = :conversationId ORDER BY id ASC")
    suspend fun listByConversation(conversationId: Long): List<MemoryEntity>

    @Insert
    suspend fun insert(entity: MemoryEntity): Long

    @Query("UPDATE memories SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun setStatus(
        id: Long,
        status: String,
        updatedAt: Long,
    )
}
