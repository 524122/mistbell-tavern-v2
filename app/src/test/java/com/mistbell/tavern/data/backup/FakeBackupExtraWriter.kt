package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.SettingEntity

/**
 * 假写入端口：绑定、账本、设置，以及覆盖恢复前的清空。
 */
internal class FakeBackupExtraWriter(
    private val data: FakeBackupData,
) : BackupExtraWriter {
    override suspend fun insertBinding(entity: BindingEntity): Long {
        val id = data.newId()
        data.bindings += entity.copy(id = id)
        return id
    }

    override suspend fun insertLedger(entity: LedgerEntity): Long {
        val id = data.newId()
        data.ledgers += entity.copy(id = id)
        return id
    }

    override suspend fun upsertSetting(entity: SettingEntity) {
        val existing = data.settings.indexOfFirst { it.key == entity.key }
        if (existing >= 0) data.settings[existing] = entity else data.settings += entity
    }

    override suspend fun settingValue(key: String): String? = data.settings.firstOrNull { it.key == key }?.value

    override suspend fun clearAll() {
        data.characters.clear()
        data.worldBooks.clear()
        data.conversations.clear()
        data.messages.clear()
        data.memories.clear()
        data.playEntries.clear()
        data.storyBindings.clear()
        data.bindings.clear()
        data.ledgers.clear()
        data.settings.clear()
    }
}
