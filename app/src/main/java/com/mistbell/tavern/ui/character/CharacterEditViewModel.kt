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

    private val _nameError = MutableStateFlow<String?>(null)
    val nameError: StateFlow<String?> = _nameError.asStateFlow()

    private var characterId = 0L
    private var createdAt = 0L

    fun load(id: Long) {
        characterId = id
        viewModelScope.launch {
            val entity = characterRepository.get(id) ?: return@launch
            createdAt = entity.createdAt
            val parsed = CardParser.parse(entity.cardJson) ?: return@launch
            // 旧数据的卡里没有名字，实体名却还在：按实体名填回去。
            // 不然只改一句描述也会被「先起个名字」拦住。
            _card.value = if (parsed.name.isBlank()) parsed.copy(name = entity.name) else parsed
        }
    }

    fun update(transform: (CharacterCard) -> CharacterCard) {
        val next = transform(_card.value)
        // 只有名字变了才清提示：改描述不该把「先起个名字」抹掉。
        if (next.name != _card.value.name) _nameError.value = null
        _card.value = next
    }

    fun save(onSaved: (Long) -> Unit) {
        val name = _card.value.name.trim()
        if (name.isEmpty()) {
            // 名字空着也存得进去，存成「未命名角色」：用户回来不知道存成了什么。
            _nameError.value = NAME_REQUIRED
            return
        }
        _nameError.value = null
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // 不带立绘标识。已有角色只更新名称、卡和更新时间，
            // 加载时读到的空标识不能盖掉迁移随后写上的新标识。
            val entity =
                CharacterEntity(
                    id = characterId,
                    name = name,
                    cardJson = CardJson.canonical(_card.value.copy(name = name)),
                    createdAt = if (createdAt == 0L) now else createdAt,
                    updatedAt = now,
                )
            val id = characterRepository.save(entity)
            onSaved(id)
        }
    }

    private companion object {
        const val NAME_REQUIRED = "先给角色起个名字"
    }
}
