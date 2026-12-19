package com.mistbell.tavern.ui.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.BuildConfig
import com.mistbell.tavern.data.backup.BackupArchive
import com.mistbell.tavern.data.backup.BackupArchiveData
import com.mistbell.tavern.data.backup.BackupReadResult
import com.mistbell.tavern.data.backup.BackupRepository
import com.mistbell.tavern.data.backup.RestoreMode
import com.mistbell.tavern.data.backup.RestoreOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 备份页的状态。
 */
data class BackupUiState(
    val busy: Boolean = false,
    val notice: String? = null,
    val noticeIsError: Boolean = false,
    val pending: PendingBackup? = null,
    val localCharacters: Int = 0,
    val localConversations: Int = 0,
)

/**
 * 已经读进来、等着用户决定怎么恢复的备份。
 *
 * 立绘的字节也留着：恢复要一次写完，中途再读一次文件会读到不同的内容。
 */
data class PendingBackup(
    val archive: BackupArchiveData,
    val characters: Int,
    val conversations: Int,
    val messages: Int,
    val memories: Int,
    val exportedAt: Long,
    val appVersion: String,
)

/**
 * 备份页的状态与动作。
 */
class BackupViewModel(
    private val repository: BackupRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    /** 导出整库备份，写到用户选的文件。 */
    fun export(
        resolver: ContentResolver,
        uri: Uri,
    ) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, notice = null, noticeIsError = false) }
            val notice = withContext(Dispatchers.IO) { exportTo(resolver, uri) }
            _state.update { it.copy(busy = false, notice = notice.text, noticeIsError = notice.isError) }
        }
    }

    /** 读一份备份，先只读，不写库。用户确认后才恢复。 */
    fun pick(
        resolver: ContentResolver,
        uri: Uri,
    ) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, notice = null, noticeIsError = false) }
            val result = withContext(Dispatchers.IO) { readPending(resolver, uri) }
            _state.update { current ->
                when (result) {
                    is PendingRead.Ok ->
                        current.copy(
                            busy = false,
                            pending = result.pending,
                            localCharacters = result.localCharacters,
                            localConversations = result.localConversations,
                        )

                    is PendingRead.Failed ->
                        current.copy(busy = false, notice = result.text, noticeIsError = true)
                }
            }
        }
    }

    /** 按用户选的方式恢复。 */
    fun restore(mode: RestoreMode) {
        val pending = _state.value.pending ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, notice = null, noticeIsError = false) }
            val outcome = withContext(Dispatchers.IO) { repository.restore(pending.archive, mode) }
            _state.update { current ->
                when (outcome) {
                    is RestoreOutcome.Restored ->
                        current.copy(
                            busy = false,
                            pending = null,
                            notice = restoredNotice(outcome, mode),
                            noticeIsError = false,
                        )

                    is RestoreOutcome.Failed ->
                        current.copy(busy = false, notice = outcome.reason, noticeIsError = true)
                }
            }
        }
    }

    /** 放弃这份待恢复的备份。 */
    fun dismissPending() {
        _state.update { it.copy(pending = null) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun exportTo(
        resolver: ContentResolver,
        uri: Uri,
    ): BackupNotice {
        return try {
            val exported = repository.exportArchive(BuildConfig.VERSION_NAME)
            val stream = resolver.openOutputStream(uri) ?: return BackupNotice(EXPORT_UNWRITABLE, isError = true)
            stream.use { it.write(exported.bytes) }
            BackupNotice(exportedNotice(exported.missingPortraits, exported.characters), isError = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: IOException) {
            BackupNotice(EXPORT_FAILED, isError = true)
        } catch (ignored: SecurityException) {
            BackupNotice(EXPORT_DENIED, isError = true)
        } catch (failure: Exception) {
            BackupNotice(failure.message ?: EXPORT_FAILED, isError = true)
        }
    }

    private suspend fun readPending(
        resolver: ContentResolver,
        uri: Uri,
    ): PendingRead {
        val bytes = readBytes(resolver, uri)
        return when (val result = bytes?.let { BackupArchive.read(it) }) {
            null -> PendingRead.Failed(IMPORT_UNREADABLE)
            is BackupReadResult.Failed -> PendingRead.Failed(result.detail)
            is BackupReadResult.Ok -> pendingOf(result.archive)
        }
    }

    /** 读文件。读不出来就说读不出来，不假装文件是空的。 */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun readBytes(
        resolver: ContentResolver,
        uri: Uri,
    ): ByteArray? =
        try {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: Exception) {
            null
        }

    /** 备份读进来了，等用户决定怎么恢复。 */
    private suspend fun pendingOf(archive: BackupArchiveData): PendingRead {
        val counts = repository.localCounts()
        return PendingRead.Ok(
            pending =
                PendingBackup(
                    archive = archive,
                    characters = archive.payload.characters.size,
                    conversations = archive.payload.conversations.size,
                    messages = archive.payload.messages.size,
                    memories = archive.payload.memories.size,
                    exportedAt = archive.manifest.exportedAt,
                    appVersion = archive.manifest.appVersion,
                ),
            localCharacters = counts.characters,
            localConversations = counts.conversations,
        )
    }

    private fun exportedNotice(
        missingPortraits: Int,
        characters: Int,
    ): String {
        val base = "已导出 " + characters + " 个角色的备份"
        return if (missingPortraits > 0) base + "，" + missingPortraits + " 张立绘没能读出来" else base
    }

    private fun restoredNotice(
        outcome: RestoreOutcome.Restored,
        mode: RestoreMode,
    ): String {
        val summary = outcome.summary
        val prefix = if (mode == RestoreMode.OVERWRITE) "已覆盖恢复" else "已合并恢复"
        return prefix + "：" + summary.characters + " 个角色、" +
            summary.conversations + " 个会话、" +
            summary.messages + " 条消息、" +
            summary.memories + " 条记忆"
    }

    /** 一句要显示给用户看的话。 */
    private data class BackupNotice(
        val text: String,
        val isError: Boolean,
    )

    /** 读备份的结果。 */
    private sealed interface PendingRead {
        class Ok(
            val pending: PendingBackup,
            val localCharacters: Int,
            val localConversations: Int,
        ) : PendingRead

        class Failed(val text: String) : PendingRead
    }

    private companion object {
        const val EXPORT_FAILED = "导出失败"
        const val EXPORT_DENIED = "没有权限写入这个文件"
        const val EXPORT_UNWRITABLE = "写不了导出文件"
        const val IMPORT_UNREADABLE = "读不了这个文件"
    }
}
