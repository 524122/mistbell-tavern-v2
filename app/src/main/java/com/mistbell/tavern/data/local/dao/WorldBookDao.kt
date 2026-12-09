package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.WorldBookEntity

@Dao
interface WorldBookDao {
    @Query("SELECT * FROM world_books WHERE character_id = :characterId LIMIT 1")
    suspend fun getByCharacter(characterId: Long): WorldBookEntity?

    @Query("SELECT * FROM world_books WHERE id = :id")
    suspend fun getById(id: Long): WorldBookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WorldBookEntity): Long

    @Query("DELETE FROM world_books WHERE character_id = :characterId")
    suspend fun deleteByCharacter(characterId: Long)
}
