package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity

/**
 * 玩法表只追加、不就地覆盖。
 *
 * 状态、判定、叙述确认与场景转换都按锚点挂在消息树上，读取时沿活跃路径折叠；
 * 分支各自拥有自己的事件，回退与切换不需要改行。
 */
@Dao
interface PlayDao {
    @Query("SELECT * FROM play_entries WHERE conversation_id = :conversationId ORDER BY id ASC")
    suspend fun list(conversationId: Long): List<PlayEntryEntity>

    @Insert
    suspend fun insert(entity: PlayEntryEntity): Long

    @Query("SELECT * FROM story_bindings WHERE conversation_id = :conversationId")
    suspend fun storyBinding(conversationId: Long): StoryBindingEntity?

    /** 绑定只写一次：已有绑定时保留原版本，不被后来的调用改写。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun bindStory(entity: StoryBindingEntity): Long
}
