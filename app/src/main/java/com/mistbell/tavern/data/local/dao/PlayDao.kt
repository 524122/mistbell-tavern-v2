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

    /**
     * 这场会话里已经用过的最大事件 ID。
     *
     * 事件 ID 既是随机种子也是每一行的 turnId：界面重建后要接着往上排，不能用回旧值。
     */
    @Query("SELECT MAX(turn_id) FROM play_entries WHERE conversation_id = :conversationId")
    suspend fun latestTurnId(conversationId: Long): Long?

    /**
     * 清掉这一轮已经叙述过的判定，以及更早仍挂着的判定。
     *
     * 比 [checkId] 新的行不动：那些是装配之后才发生的检定，留给再下一轮。
     */
    @Query(
        "UPDATE play_entries SET pending_prompt = 0 WHERE conversation_id = :conversationId " +
            "AND kind = :kind AND id <= :checkId AND pending_prompt != 0",
    )
    suspend fun clearPendingUpTo(
        conversationId: Long,
        kind: String,
        checkId: Long,
    )
}
