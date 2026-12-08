package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 角色表：一行 = 一张角色卡。
 *
 * 为什么不把卡的字段拆成列：ST 卡的字段随版本增长（v3 又加了 nickname、source、
 * group_only_greetings 等），拆列意味着每加一个字段都要改表结构、补迁移、补迁移测试。
 * 这里只留检索需要的 name 列，卡本体整体以 JSON 存进 card_json，
 * 导出时能原样写回，未知字段也不丢。
 *
 * portrait_key 是本机立绘文件名，不是酒馆字段，所以不进 card_json（那份 JSON 会原样导出）。
 * 文件名不用角色 id：导入在提交前就把图改好名，提交失败时 SQLite 会把同一个 id 发给下一行。
 * 下一行自己没有图时，按 id 去读就会读到上一张卡的立绘。标识和角色行在同一次事务里，提交失败时标识也不在。
 */
@Entity(tableName = "characters")
data class CharacterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "card_json") val cardJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "portrait_key") val portraitKey: String? = null,
)
