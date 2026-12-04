package com.mistbell.tavern.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptAssembly
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import com.mistbell.tavern.network.LlmRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * 聊天页的状态。
 */
data class ChatUiState(
    val characterName: String = "",
    val messages: List<MessageEntity> = emptyList(),
    val input: String = "",
    val streamingText: String = "",
    val trace: InjectionTrace? = null,
    val error: String? = null,
    val sending: Boolean = false,
)

/**
 * 聊天页的逻辑：装配提示词 → 流式请求 → 落库。
 */
class ChatViewModel(
    private val characterRepository: CharacterRepository,
    private val chatRepository: ChatRepository,
    private val providerRepository: ProviderRepository,
    private val worldBookRepository: WorldBookRepository,
    private val settingsRepository: SettingsRepository,
    private val httpClient: OkHttpClient,
) : ViewModel() {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var card = CharacterCard()
    private var loadedCharacterId = 0L
    private var conversationId = 0L
    private var job: Job? = null

    fun load(characterId: Long) {
        viewModelScope.launch {
            val entity = characterRepository.get(characterId) ?: return@launch
            card = CardParser.parse(entity.cardJson) ?: return@launch
            loadedCharacterId = characterId
            _state.update { it.copy(characterName = card.name) }
            backfillWorldBook(characterId)
            conversationId = conversationOf(characterId)
            chatRepository.observeMessages(conversationId).collect { messages ->
                _state.update { it.copy(messages = messages) }
            }
        }
    }

    fun onInputChange(value: String) {
        _state.update { it.copy(input = value) }
    }

    fun send() {
        val text = _state.value.input.trim()
        if (text.isEmpty() || _state.value.sending) return
        job = viewModelScope.launch { runSend(card, text) }
    }

    fun stop() {
        job?.cancel()
    }

    /**
     * v2 时代导入的卡，世界书还躺在 card_json 里：这里补进表，之后一律按表取。
     *
     * 幂等：表里已经有就不动，免得把之后重新导入的内容冲掉。
     */
    private suspend fun backfillWorldBook(characterId: Long) {
        val embedded = card.characterBook?.let { WorldBookParser.parse(it) } ?: return
        worldBookRepository.ensureForCharacter(characterId, embedded)
    }

    private suspend fun runSend(
        currentCard: CharacterCard,
        text: String,
    ) {
        _state.update { it.copy(input = "", sending = true, error = null, streamingText = "") }
        var assembly: PromptAssembly? = null
        var accumulated = ""
        try {
            // 先取提供商：没配置就早点失败，别把用户消息先写进库。
            val provider = providerRepository.firstEnabled() ?: error("还没有配置模型提供商，先去设置里加一个。")
            val history = chatRepository.listMessages(conversationId)
            chatRepository.appendMessage(conversationId, MessageRole.USER, text)
            val built =
                PromptBuilder.build(
                    PromptRequest(
                        card = currentCard,
                        history = history,
                        userInput = text,
                        macros = MacroContext.of(currentCard, settingsRepository.getUserName()),
                        worldBook = worldBookRepository.getForCharacter(loadedCharacterId),
                        contextTokens = provider.contextTokens,
                    ),
                )
            assembly = built
            val request = LlmRequest(built.messages.map { LlmMessage(it.role, it.content) })
            val client = client(provider)
            client.stream(request).collect { chunk ->
                if (chunk.done) return@collect
                accumulated += chunk.content
                _state.update { it.copy(streamingText = accumulated) }
            }
            saveAssistant(built, accumulated)
            _state.update { it.copy(streamingText = "", sending = false, trace = built.trace) }
        } catch (error: CancellationException) {
            assembly?.let { saveAssistant(it, accumulated) }
            _state.update { it.copy(streamingText = "", sending = false) }
            throw error
        } catch (error: IOException) {
            _state.update { it.copy(streamingText = "", sending = false, error = error.message) }
        } catch (error: IllegalStateException) {
            _state.update { it.copy(streamingText = "", sending = false, error = error.message) }
        }
    }

    private suspend fun conversationOf(characterId: Long): Long {
        val existing = chatRepository.observeConversations(characterId).first()
        return existing.firstOrNull()?.id ?: chatRepository.createConversation(characterId, card.name)
    }

    private fun client(provider: ProviderEntity): LlmClient {
        val apiKey = providerRepository.apiKey(provider.id)
        if (apiKey.isNullOrBlank()) error("这个提供商还没有填 API key。")
        return LlmClient(httpClient, provider.baseUrl, provider.model, apiKey)
    }

    private suspend fun saveAssistant(
        assembly: PromptAssembly,
        content: String,
    ) {
        chatRepository.appendMessage(
            conversationId = conversationId,
            role = MessageRole.ASSISTANT,
            content = content,
            traceJson = assembly.trace.toJson(),
        )
    }
}
