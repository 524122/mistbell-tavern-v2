package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import kotlinx.coroutines.flow.first

/**
 * 真的往库里写绑定、账本与设置，覆盖恢复时也由它清空本机故事。
 */
class RoomBackupExtraWriter(
    private val tables: BackupTables,
) : BackupExtraWriter {
    override suspend fun insertBinding(entity: BindingEntity): Long = tables.bindings.insert(entity)

    override suspend fun insertLedger(entity: LedgerEntity): Long = tables.ledgers.insert(entity)

    override suspend fun upsertSetting(entity: SettingEntity) {
        tables.settings.upsert(entity)
    }

    override suspend fun settingValue(key: String): String? = tables.settings.getValue(key)

    /**
     * 清空本机的故事数据。
     *
     * 先清设置和世界书，再删角色：设置表没有外键，删角色带不走它；
     * 会话、消息、事实、玩法、绑定、账本与场景绑定都挂在会话下面，
     * 删角色时由外键级联一起带走。
     */
    override suspend fun clearAll() {
        tables.settings.deleteAll()
        tables.worldBooks.deleteAll()
        tables.characters.observeAll().first().forEach { tables.characters.deleteById(it.id) }
    }
}
