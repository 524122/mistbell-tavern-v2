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

    /**
     * 只在当前状态仍是 [requiredStatus] 时改写。
     *
     * 自动作废用它，并且要求仍是 active。抽取先读快照再等模型，
     * 等待期间玩家可能把这条锁上；按 id 改状态会把刚锁上的事实作废。
     */
    @Query(
        "UPDATE memories SET status = :status, updated_at = :updatedAt " +
            "WHERE id = :id AND status = :requiredStatus",
    )
    suspend fun setStatusIf(
        id: Long,
        status: String,
        requiredStatus: String,
        updatedAt: Long,
    ): Int
}
