package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC, id ASC")
    fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC, id ASC")
    suspend fun listByConversation(conversationId: Long): List<MessageEntity>

    /**
     * 这条会话里有没有消息。只取一条 id，不排序，也不读正文和溯源。
     *
     * 打开很长的旧对话时，开场白只需要知道「已经开始了」。
     * 带排序的整表查询会把每条消息都读出来。这里可以沿会话索引停在第一行。
     */
    @Query("SELECT id FROM messages WHERE conversation_id = :conversationId LIMIT 1")
    suspend fun anyMessageId(conversationId: Long): Long?

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    @Query("UPDATE messages SET content = :content, trace_json = :traceJson WHERE id = :id")
    suspend fun updateContent(
        id: Long,
        content: String,
        traceJson: String?,
    )

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)
}
