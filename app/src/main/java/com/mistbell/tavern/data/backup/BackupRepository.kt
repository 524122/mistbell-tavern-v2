package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.repository.ImmediateTransactions
import com.mistbell.tavern.data.repository.TransactionRunner

/**
 * 备份与恢复的门面。
 *
 * 界面只跟这一个说话：导出、恢复、看看本机现在有多少内容。
 * 真正的读表与写表分别在 [BackupExporter] 与 [BackupRestorer] 里。
 */
class BackupRepository(
    private val store: BackupStore,
    private val writer: BackupWriter,
    private val extras: BackupExtraWriter,
    private val avatars: AvatarStore,
    private val transactions: TransactionRunner = ImmediateTransactions,
    private val awaitImportReady: suspend () -> Unit = {},
) {
    private val exporter = BackupExporter(store, avatars)

    private val restorer = BackupRestorer(store, writer, extras, avatars, transactions)

    /**
     * 导出整库备份。
     *
     * 先等启动恢复把旧的 `{id}.png` 认领完：没认领时导出会写成占位图，
     * 备份里就少了玩家的立绘。
     */
    suspend fun exportArchive(appVersion: String): BackupExport {
        awaitImportReady()
        return exporter.export(appVersion)
    }

    /** 恢复。合并保留本机已有内容，覆盖先清空再写。 */
    suspend fun restore(
        archive: BackupArchiveData,
        mode: RestoreMode,
    ): RestoreOutcome = restorer.restore(archive, mode)

    /** 本机现有规模，给覆盖确认用。 */
    suspend fun localCounts(): BackupCounts {
        val snapshot = store.snapshot()
        return BackupCounts(
            characters = snapshot.characters.size,
            conversations = snapshot.conversations.size,
        )
    }
}
