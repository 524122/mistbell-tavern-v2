package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.SettingEntity

/**
 * 恢复时的尾巴：资料绑定、账本、公开设置，以及覆盖恢复前的清空。
 *
 * 单独一个端口，是为了让写主体的那个接口停在函数数阈值内。
 */
interface BackupExtraWriter {
    suspend fun insertBinding(entity: BindingEntity): Long

    suspend fun insertLedger(entity: LedgerEntity): Long

    suspend fun upsertSetting(entity: SettingEntity)

    /** 读一个设置。合并恢复时用它判断本机是不是已经改过这一项。 */
    suspend fun settingValue(key: String): String?

    /**
     * 清空本机的故事数据。
     *
     * 提供商配置不在这里动：接口地址与模型名是这台设备的，删了要用户重填。
     */
    suspend fun clearAll()
}
