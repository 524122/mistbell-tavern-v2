package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.PlayEntryEntity

@Dao
interface PlayDao {
    @Query("SELECT * FROM play_entries WHERE conversation_id = :conversationId ORDER BY id ASC")
    suspend fun list(conversationId: Long): List<PlayEntryEntity>

    @Query(
        "DELETE FROM play_entries WHERE conversation_id = :conversationId AND kind = :kind AND path = :path",
    )
    suspend fun deleteCell(
        conversationId: Long,
        kind: String,
        path: String,
    )

    @Insert
    suspend fun insert(entity: PlayEntryEntity): Long
}
