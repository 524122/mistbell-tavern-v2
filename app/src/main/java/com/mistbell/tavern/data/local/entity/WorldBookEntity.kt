package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 世界书表：一行 = 一本书（卡内嵌的那本，或将来导入的独立世界书）。
 *
 * 为什么不把条目拆成行、字段拆成列：条目的字段随酒馆版本增长（sticky、分组权重、
 * 递归开关……），拆列意味着每加一个字段都要改表结构、补迁移、补迁移测试。
 * 与 CharacterEntity 同一个理由：整本以 JSON 存进 book_json，
 * 存的还是 WorldBookJson 的规范化形状，导出时原样写回就是酒馆认的字段名，未知字段也不丢。
 *
 * character_id 为空表示独立世界书（M4 的导入导出中心才会用到）；
 * 卡内嵌书的物化结果一定带值。删角色时级联删掉它的世界书。
 */
@Entity(
    tableName = "world_books",
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["character_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["character_id"])],
)
data class WorldBookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "character_id") val characterId: Long? = null,
    @ColumnInfo(name = "book_json") val bookJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
