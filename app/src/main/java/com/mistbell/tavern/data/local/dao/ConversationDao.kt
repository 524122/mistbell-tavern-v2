package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE character_id = :characterId ORDER BY updated_at DESC")
    fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: Long): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversationEntity): Long

    @Query("UPDATE conversations SET updated_at = :updatedAt WHERE id = :id")
    suspend fun touch(
        id: Long,
        updatedAt: Long,
    )

    /**
     * 只改叶节点。
     *
     * 不用整行 REPLACE：REPLACE 会把 memory_enabled 和别的列一起抹掉。
     */
    @Query("UPDATE conversations SET active_leaf_message_id = :leafId, updated_at = :updatedAt WHERE id = :id")
    suspend fun setLeaf(
        id: Long,
        leafId: Long,
        updatedAt: Long,
    )

    /**
     * 只改玩法开关。
     *
     * 不用整行 REPLACE：REPLACE 会把 memory_enabled、叶节点和别的列一起抹掉。
     */
    @Query("UPDATE conversations SET play_enabled = :enabled WHERE id = :id")
    suspend fun setPlayEnabled(
        id: Long,
        enabled: Boolean,
    )

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: Long)
}
