package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.CharacterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CharacterDao {
    @Query("SELECT * FROM characters ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<CharacterEntity>>

    @Query("SELECT * FROM characters WHERE id = :id")
    suspend fun getById(id: Long): CharacterEntity?

    @Query("SELECT * FROM characters WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): CharacterEntity?

    /** 还没有立绘标识的行。启动时用来认旧版本留下的 `{id}.png`。 */
    @Query("SELECT * FROM characters WHERE portrait_key IS NULL")
    suspend fun listWithoutPortrait(): List<CharacterEntity>

    /** 已经落库的立绘标识。启动清理只留这些文件，不把卡 JSON 读出来。 */
    @Query("SELECT portrait_key FROM characters WHERE portrait_key IS NOT NULL")
    suspend fun listPortraitKeys(): List<String>

    /**
     * 只补空着的立绘标识，返回改到的行数。
     * 整行替换会先删掉角色行，外键会把会话、消息和世界书一起删掉。
     * 0 行表示这行已经没了，或者标识已经被写上，调用方不能再把这一行插回去。
     */
    @Query("UPDATE characters SET portrait_key = :key WHERE id = :id AND portrait_key IS NULL")
    suspend fun assignPortraitKey(
        id: Long,
        key: String,
    ): Int

    /**
     * 只改名称、卡 JSON 和更新时间，不动立绘标识。
     * 编辑若整行替换，会把启动迁移刚写上的标识盖回空，也会先删掉角色行，
     * 会话、消息和世界书跟着级联删除。
     */
    @Query(
        "UPDATE characters SET name = :name, card_json = :cardJson, " +
            "updated_at = :updatedAt WHERE id = :id",
    )
    suspend fun updateCard(
        id: Long,
        name: String,
        cardJson: String,
        updatedAt: Long,
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CharacterEntity): Long

    @Query("DELETE FROM characters WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM characters")
    suspend fun count(): Int
}
