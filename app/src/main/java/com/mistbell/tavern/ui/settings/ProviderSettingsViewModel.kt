package com.mistbell.tavern.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.repository.ProviderRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 提供商设置页的状态与保存。
 */
class ProviderSettingsViewModel(
    private val providerRepository: ProviderRepository,
) : ViewModel() {
    val providers: StateFlow<List<ProviderEntity>> =
        providerRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    fun save(
        provider: ProviderEntity,
        apiKey: String,
    ) {
        viewModelScope.launch {
            val id = providerRepository.save(provider)
            if (apiKey.isNotBlank()) {
                providerRepository.putApiKey(id, apiKey)
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch { providerRepository.delete(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
