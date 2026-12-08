package com.mistbell.tavern.ui.character

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 角色编辑页的状态与保存。
 */
class CharacterEditViewModel(
    private val characterRepository: CharacterRepository,
) : ViewModel() {
    private val _card = MutableStateFlow(CharacterCard())
    val card: StateFlow<CharacterCard> = _card.asStateFlow()

    private var characterId = 0L
    private var createdAt = 0L

    fun load(id: Long) {
        characterId = id
        viewModelScope.launch {
            val entity = characterRepository.get(id) ?: return@launch
            createdAt = entity.createdAt
            CardParser.parse(entity.cardJson)?.let { _card.value = it }
        }
    }

    fun update(transform: (CharacterCard) -> CharacterCard) {
        _card.value = transform(_card.value)
    }

    fun save(onSaved: (Long) -> Unit) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // 不带立绘标识。已有角色只更新名称、卡和更新时间，
            // 加载时读到的空标识不能盖掉迁移随后写上的新标识。
            val entity =
                CharacterEntity(
                    id = characterId,
                    name = _card.value.name.ifBlank { "未命名角色" },
                    cardJson = CardJson.canonical(_card.value),
                    createdAt = if (createdAt == 0L) now else createdAt,
                    updatedAt = now,
                )
            val id = characterRepository.save(entity)
            onSaved(id)
        }
    }
}
