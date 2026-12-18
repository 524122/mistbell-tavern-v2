package com.mistbell.tavern.ui.character

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.LegacyPortraitKeep
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.StoryOpener
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.story.BuiltInStory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 导出有没有写成。成功和失败都告诉界面，不再静默丢掉。 */
data class ExportNotice(
    val text: String,
    val isError: Boolean,
)

/**
 * 角色列表页的状态与动作。
 */
class CharacterListViewModel(
    private val characterRepository: CharacterRepository,
    private val worldBookRepository: WorldBookRepository,
    private val avatarStore: AvatarStore,
    private val storyGateway: StoryOpener? = null,
    private val awaitImportReady: suspend () -> Unit = {},
) : ViewModel() {
    private val cardImporter =
        CardImporter(characterRepository, worldBookRepository, avatarStore, awaitImportReady)

    val characters: StateFlow<List<CharacterEntity>> =
        characterRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    private val _exportNotice = MutableStateFlow<ExportNotice?>(null)
    val exportNotice: StateFlow<ExportNotice?> = _exportNotice.asStateFlow()

    private val _storyError = MutableStateFlow<String?>(null)
    val storyError: StateFlow<String?> = _storyError.asStateFlow()

    /** 角色列表上的内置故事入口；没有注入时为空，不凭空造故事。 */
    val builtInStories: List<BuiltInStory> = storyGateway?.entries.orEmpty()

    fun importCard(
        resolver: ContentResolver,
        uri: Uri,
    ) {
        viewModelScope.launch {
            _importError.value = null
            _exportNotice.value = null
            _importError.value = withContext(Dispatchers.IO) { readAndImport(resolver, uri) }
        }
    }

    /**
     * 先等启动恢复把旧的 `{id}.png` 认领完，再按 id 读库。
     * 列表快照可能还停在认领前，那时立绘标识是空的，导出会写成占位图。
     * 复制失败而旧图还在时，标识仍是空的，要改读那张确认留下的旧图。
     */
    suspend fun exportBytes(characterId: Long): ByteArray? {
        awaitImportReady()
        val entity = characterRepository.get(characterId)
        val card = entity?.let { CardParser.parse(it.cardJson) }
        val image = entity?.let { imageFor(it) }
        return card?.let { StCardCodec.write(it, image) }
    }

    /** 读原图、重写、写到用户选的文件，都在 IO 线程。结果写到 [exportNotice]。 */
    fun exportCard(
        resolver: ContentResolver,
        characterId: Long,
        uri: Uri,
    ) {
        viewModelScope.launch {
            _importError.value = null
            _exportNotice.value = null
            _exportNotice.value = withContext(Dispatchers.IO) { exportNoticeFor(resolver, characterId, uri) }
        }
    }

    /**
     * 点内置故事的「开始」：宿主创建或找回内置角色与绑定会话，再进聊天页。
     * 失败只提示错误，不导航；重复点击走同一入口，不重复造角色。
     */
    @Suppress("TooGenericExceptionCaught")
    fun startBuiltInStory(
        key: String,
        onOpened: (Long) -> Unit,
    ) {
        val gateway = storyGateway
        if (gateway == null) {
            _storyError.value = STORY_UNAVAILABLE
            return
        }
        viewModelScope.launch {
            _storyError.value = null
            try {
                onOpened(gateway.open(key))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _storyError.value = error.message ?: STORY_FAILED
            }
        }
    }

    fun delete(characterId: Long) {
        viewModelScope.launch {
            // 行删掉之后就拿不到标识了。先记下再删文件。
            val portraitKey = characterRepository.get(characterId)?.portraitKey
            characterRepository.delete(characterId)
            if (removePortraits(portraitKey, characterId)) return@launch
            // 删不掉的文件已经没有角色行，不会进下次启动的保留集合。
            // 这里不能扫整个目录：正在导入的暂存可能还在写。
        }
    }

    /**
     * 认领失败时标识是空的，图还留在 `{id}.png`。
     * 只按标识删会跳过它，确认框却说立绘会一起去掉。
     * 返回 false 表示还有文件留在目录里，等启动清扫再删。
     */
    private fun removePortraits(
        portraitKey: String?,
        characterId: Long,
    ): Boolean {
        val keyed = avatarStore.delete(portraitKey)
        if (portraitKey != null) return keyed
        return avatarStore.delete(characterId.toString())
    }

    private suspend fun readAndImport(
        resolver: ContentResolver,
        uri: Uri,
    ): String? {
        val opened = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }
        val openFailure = opened.exceptionOrNull()
        if (openFailure is CancellationException) throw openFailure
        val bytes = opened.getOrNull() ?: return IMPORT_UNREADABLE
        return when (cardImporter.import(bytes)) {
            CardImportResult.Imported -> null
            CardImportResult.NotACard -> IMPORT_NOT_A_CARD
            CardImportResult.RolledBack -> IMPORT_ROLLED_BACK
            CardImportResult.SaveFailed -> IMPORT_SAVE_FAILED
            CardImportResult.CleanupFailed -> IMPORT_CLEANUP_FAILED
        }
    }

    /**
     * 不删除用户选中的 URI。选择器交回来的可能是新建文档，也可能是覆盖已有文件；
     * 读立绘或找不到角色时输出流还没打开，这时删除会把原文件直接抹掉。
     */
    private suspend fun exportNoticeFor(
        resolver: ContentResolver,
        characterId: Long,
        uri: Uri,
    ): ExportNotice {
        return try {
            writeExport(resolver, characterId, uri)
            ExportNotice(EXPORT_OK, isError = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: IOException) {
            ExportNotice(EXPORT_FAILED, isError = true)
        } catch (ignored: SecurityException) {
            ExportNotice(EXPORT_DENIED, isError = true)
        } catch (failure: IllegalStateException) {
            ExportNotice(failure.message ?: EXPORT_FAILED, isError = true)
        }
    }

    /**
     * 有标识就按标识读。没有标识时，只有这次恢复确认留下的旧图才按角色 id 读。
     * 旧图也读不出来就明确失败，不用占位图假装已经导出。
     */
    private fun imageFor(entity: CharacterEntity): ByteArray? {
        val keptLegacy = entity.portraitKey == null && LegacyPortraitKeep.contains(entity.id)
        if (!keptLegacy) return avatarStore.read(entity.portraitKey)
        return avatarStore.read(entity.id.toString()) ?: error(EXPORT_LEGACY_UNREADABLE)
    }

    private suspend fun writeExport(
        resolver: ContentResolver,
        characterId: Long,
        uri: Uri,
    ) {
        val bytes = exportBytes(characterId) ?: error(EXPORT_MISSING)
        val stream = resolver.openOutputStream(uri) ?: error(EXPORT_UNWRITABLE)
        stream.use { it.write(bytes) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val IMPORT_NOT_A_CARD = "这个文件不是角色卡：需要酒馆的 PNG 卡或 JSON 卡"
        const val IMPORT_UNREADABLE = "读不了这个文件"
        const val IMPORT_ROLLED_BACK = "导入没有完成，已撤销写入"
        const val IMPORT_SAVE_FAILED = "角色写入失败"
        const val IMPORT_CLEANUP_FAILED = "导入没有完成，没能撤销已写入的内容"
        const val EXPORT_OK = "已导出"
        const val EXPORT_FAILED = "导出失败"
        const val EXPORT_DENIED = "没有权限写入这个文件"
        const val EXPORT_MISSING = "这张卡导不出来"
        const val EXPORT_UNWRITABLE = "写不了导出文件"
        const val EXPORT_LEGACY_UNREADABLE = "这张卡的旧立绘没能读出来"
        const val STORY_FAILED = "内置故事暂时打不开"
        const val STORY_UNAVAILABLE = "内置故事暂时打不开"
    }
}
