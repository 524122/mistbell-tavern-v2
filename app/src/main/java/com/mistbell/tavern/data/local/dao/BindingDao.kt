package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.BindingEntity

@Dao
interface BindingDao {
    @Insert
    suspend fun insert(entity: BindingEntity): Long

    @Query(
        "SELECT * FROM bindings WHERE conversation_id = :conversationId AND kind = :kind AND enabled = 1 " +
            "ORDER BY position ASC, id ASC LIMIT 1",
    )
    suspend fun firstEnabled(
        conversationId: Long,
        kind: String,
    ): BindingEntity?
}
