package com.mistbell.tavern.ui.character

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.PngCodec
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 角色列表页的状态与动作。
 */
class CharacterListViewModel(
    private val characterRepository: CharacterRepository,
    private val worldBookRepository: WorldBookRepository,
    private val avatarStore: AvatarStore,
) : ViewModel() {
    val characters: StateFlow<List<CharacterEntity>> =
        characterRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    fun importCard(
        resolver: ContentResolver,
        uri: Uri,
    ) {
        viewModelScope.launch {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            val card = bytes?.let { StCardCodec.read(it) }
            if (card == null) {
                _importError.value = "这个文件不是角色卡：需要酒馆的 PNG 卡或 JSON 卡"
                return@launch
            }
            _importError.value = null
            val now = System.currentTimeMillis()
            val characterId =
                characterRepository.save(
                    CharacterEntity(
                        name = card.name.ifBlank { "未命名角色" },
                        cardJson = CardJson.canonical(card),
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            // 原卡是 PNG 就把整张图留下来：导出时只换卡数据文本块，立绘才不会被占位图顶掉。
            if (PngCodec.isPng(bytes)) {
                avatarStore.write(characterId, bytes)
            }
            // 卡里内嵌的世界书物化进独立表：之后的触发、注入与导出都以表为准。
            val book = card.characterBook?.let { WorldBookParser.parse(it) }
            worldBookRepository.replaceForCharacter(characterId, book)
        }
    }

    fun exportBytes(characterId: Long): ByteArray? {
        val entity = characters.value.firstOrNull { it.id == characterId }
        val card = entity?.let { CardParser.parse(it.cardJson) }
        return card?.let { StCardCodec.write(it, avatarStore.read(characterId)) }
    }

    fun delete(characterId: Long) {
        viewModelScope.launch {
            characterRepository.delete(characterId)
            avatarStore.delete(characterId)
        }
    }

    fun clearImportError() {
        _importError.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
