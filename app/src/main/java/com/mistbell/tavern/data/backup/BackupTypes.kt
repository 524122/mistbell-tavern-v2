package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.dao.WorldBookDao

/**
 * 备份要碰的那些表。
 *
 * 收成一个对象，是为了让构造函数停在参数阈值内。
 * 单测用手写假 DAO 接进来，真机用 Room 的 DAO。
 */
data class BackupTables(
    val characters: CharacterDao,
    val conversations: ConversationDao,
    val messages: MessageDao,
    val memories: MemoryDao,
    val worldBooks: WorldBookDao,
    val bindings: BindingDao,
    val play: PlayDao,
    val ledgers: LedgerDao,
    val settings: SettingsDao,
)

/**
 * 备份读不出来时抛的异常。
 *
 * 带着原因与一句能直接显示给人看的话：校验的每一层都用它往上报，
 * 上层统一翻译，不用每处都写一遍错误文案。
 */
class BackupFormatException(
    val reason: BackupFailure,
    override val message: String,
) : Exception(message)

/** 读出来的备份。 */
data class BackupArchiveData(
    val manifest: BackupManifest,
    val payload: BackupPayload,
    val portraits: Map<String, ByteArray>,
)

/** 读备份的结果。失败时给一句能直接显示给人看的话。 */
sealed interface BackupReadResult {
    data class Ok(val archive: BackupArchiveData) : BackupReadResult

    data class Failed(
        val reason: BackupFailure,
        val detail: String,
    ) : BackupReadResult
}

/** 备份读不出来的原因。 */
enum class BackupFailure {
    NOT_A_BACKUP,
    UNSUPPORTED_VERSION,
    MISSING_PART,
    DAMAGED,
    TOO_LARGE,
    INVALID_CONTENT,
}

/** 恢复方式。 */
enum class RestoreMode {
    /** 把备份当新故事放进来，本机已有内容不动。 */
    MERGE,

    /** 先清空本机故事，再写入备份。需要用户明确确认。 */
    OVERWRITE,
}

/** 恢复写进去多少东西。 */
data class RestoreSummary(
    val characters: Int,
    val conversations: Int,
    val messages: Int,
    val memories: Int,
    val playEntries: Int,
)

/** 导出的结果。 */
data class BackupExport(
    val bytes: ByteArray,
    val characters: Int,
    val conversations: Int,
    val messages: Int,
    val missingPortraits: Int,
)

/** 恢复的结局。 */
sealed interface RestoreOutcome {
    data class Restored(val summary: RestoreSummary) : RestoreOutcome

    data class Failed(val reason: String) : RestoreOutcome
}

/** 本机现有的规模，给覆盖确认用。 */
data class BackupCounts(
    val characters: Int,
    val conversations: Int,
)
