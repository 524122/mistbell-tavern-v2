package com.mistbell.tavern.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.network.ProviderEndpoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _urlError = MutableStateFlow<String?>(null)
    val urlError: StateFlow<String?> = _urlError.asStateFlow()

    /**
     * 地址过不了 OkHttp 就不保存。
     *
     * 非法地址配上密钥后，发送时构建请求会抛 IllegalArgumentException。
     * 返回 false 时表单留在原地，让用户改完再存。
     */
    fun save(
        provider: ProviderEntity,
        apiKey: String,
    ): Boolean {
        val baseUrl = provider.baseUrl.trim()
        if (!ProviderEndpoint.accepts(baseUrl)) {
            _urlError.value = INVALID_URL
            return false
        }
        _urlError.value = null
        val stored = if (baseUrl == provider.baseUrl) provider else provider.copy(baseUrl = baseUrl)
        viewModelScope.launch {
            val id = providerRepository.save(stored)
            if (apiKey.isNotBlank()) {
                providerRepository.putApiKey(id, apiKey)
            }
        }
        return true
    }

    fun clearUrlError() {
        _urlError.value = null
    }

    fun delete(id: Long) {
        viewModelScope.launch { providerRepository.delete(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val INVALID_URL = "接口地址要写成 http 或 https 链接。"
    }
}
