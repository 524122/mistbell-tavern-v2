package com.mistbell.tavern.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.capability.PlayRecordKind
import com.mistbell.tavern.capability.PlayRow
import com.mistbell.tavern.capability.PlaySheet
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.StoryJournal
import com.mistbell.tavern.capability.StoryJournalSection
import com.mistbell.tavern.capability.scene.ActionOffer
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.data.chat.BranchPoint
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.memory.BranchFacts
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.LedgerView
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.host.PlayAction
import com.mistbell.tavern.host.PlayActions
import com.mistbell.tavern.host.SendRequest
import com.mistbell.tavern.host.SendStopped
import com.mistbell.tavern.host.TurnRecovery
import com.mistbell.tavern.host.TurnRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 聊天页的状态。
 *
 * memories 只含还有效的事实。作废的不放进来，面板上的「记得 N」才是当前记得的。
 */
data class ChatUiState(
    val characterName: String = "",
    /** 当前分支上的消息，从根到活跃叶。别的分支不在消息区里。 */
    val messages: List<MessageEntity> = emptyList(),
    /** 当前路径上的分叉点：这些地方还有别的路可以走。 */
    val branchPoints: List<BranchPoint> = emptyList(),
    /** 末尾是角色回复时，可以重新生成一次。 */
    val canRegenerate: Boolean = false,
    /** 分支操作的结果提示：已经切过去了、已经回到选择点之前了。 */
    val branchNotice: String? = null,
    val memories: List<MemoryFact> = emptyList(),
    val playRows: List<PlayRow> = emptyList(),
    /** 当前路径解析出的场景名；没有绑定故事或场景冲突时为空，不猜也不补。 */
    val sceneLabel: String? = null,
    /** 当前场景里由宿主定义的可用行动；普通卡、旧会话与冲突状态为空。 */
    val actionOffers: List<ActionOffer> = emptyList(),
    val checkText: String? = null,
    val playEnabled: Boolean = false,
    val playNotice: String? = null,
    val checkPending: Boolean = false,
    val input: String = "",
    val streamingText: String = "",
    val trace: InjectionTrace? = null,
    /** 故事记录：经历、已知线索、状态变化与判定历史。 */
    val journal: List<StoryJournalSection> = emptyList(),
    /** 路径上的判定：待叙述的和最近一次。幕后详情按这个列明细。 */
    val checks: List<StoredCheck> = emptyList(),
    /** 提供商的上下文预算，幕后详情用它算这一次占了多少。 */
    val contextTokens: Int = 0,
    /** 最近一次规则行动的结果句：故事现场显示「最近后果」。 */
    val recentOutcome: String? = null,
    val error: String? = null,
    val sending: Boolean = false,
    val settling: Boolean = false,
    /** 开场白已经处理完。会话行会先出现，这条为真之后发送才不会插到开场白前面。 */
    val ready: Boolean = false,
) {
    /** 准备好之前发送按钮不可用。页面和测试都看 [ready]，避免抢在开场白前面。 */
    fun sendEnabled(): Boolean = ready

    /**
     * 当前分支上还记得的事。
     *
     * 别的分支记住的事，这条路上没发生过，面板上不列。
     * 事实本身还在库里：切回那条分支，它又该被记起来了。
     */
    fun branchMemories(): List<MemoryFact> {
        val pathIds = messages.map { it.id }.toSet()
        return memories.filter { BranchFacts.keeps(it.sourceMessageId, pathIds) }
    }
}

/**
 * 聊天页只留状态。一轮怎么装配、怎么落库，在 [TurnRunner]。
 */
class ChatViewModel(
    private val characterRepository: CharacterRepository,
    private val runner: TurnRunner,
) : ViewModel() {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var card = CharacterCard()
    private var loadedCharacterId = 0L
    private var conversationId = 0L
    private var job: Job? = null
    private val actionFlow =
        ChatActionFlow(
            _state,
            ActionSession({ conversationId }, { loadedCharacterId }, { card }),
            runner,
            { refreshMemories() },
        )

    /**
     * 分支操作：切分支、回到选择点之前、重新生成。
     *
     * 放在外面，页面状态机才不超函数数阈值。
     */
    internal val branches =
        ChatBranchFlow(
            _state,
            BranchSession({ conversationId }, { loadedCharacterId }, { card }),
            runner,
            viewModelScope,
            { refreshMemories() },
        )

    /**
     * 发送期间用户又改了输入框。
     *
     * 失败回填草稿时要用：用户新写的那句不能被失败的话盖掉。
     */
    private var inputTouchedWhileSending = false

    fun load(characterId: Long) {
        viewModelScope.launch {
            val entity = characterRepository.get(characterId) ?: return@launch
            card = CardParser.parse(entity.cardJson) ?: return@launch
            loadedCharacterId = characterId
            _state.update { it.copy(characterName = card.name) }
            backfillWorldBook(card, characterId, runner.host.books)
            conversationId = conversationOf(characterId)
            // 开场白处理完才允许发送。抢发留下的「还没准备好」到这里清掉；真正的失败留在界面上。
            _state.update {
                it.copy(
                    ready = true,
                    error = if (it.error == NOT_READY) null else it.error,
                )
            }
            refreshMemories()
            openTrace()
            runner.host.chat.observeMessages(conversationId).collect { messages ->
                // 消息表变了就重算路径：别的分支不在消息区里，当前这条才是玩家在读的故事。
                branches.onMessages(messages)
            }
        }
    }

    fun onInputChange(value: String) {
        // 发送期间又改了草稿：失败回填时不能把用户新写的内容盖掉。
        if (_state.value.sending) inputTouchedWhileSending = true
        _state.update { it.copy(input = value) }
    }

    fun send() {
        val text = _state.value.input.trim()
        // 结算还没落库时也发不出去：提示词可能读到旧状态，关玩法也可能还没生效。
        if (text.isEmpty() || _state.value.sending || _state.value.settling) return
        if (!_state.value.ready || conversationId == 0L) {
            // 会话还没建好，或开场白还没写完：这时发出去会插在开场白前面，或带着空会话。
            _state.update { it.copy(error = NOT_READY) }
            return
        }
        val request = SendRequest(conversationId, loadedCharacterId, card, text)
        inputTouchedWhileSending = false
        job =
            viewModelScope.launch {
                _state.update {
                    it.copy(
                        input = "",
                        sending = true,
                        error = null,
                        streamingText = "",
                        playNotice = null,
                    )
                }
                val outcome =
                    try {
                        runner.send(request, onExtracted = { refreshMemories() }) { partial ->
                            _state.update { it.copy(streamingText = StoryOptions.parse(partial).prose) }
                        }
                    } catch (error: CancellationException) {
                        // 没标成已落库的取消，按准备阶段处理，把刚清掉的草稿还回去。
                        // 溯源回读发生在落库之后，那次取消必须自己带上已落库，不然发出去的话会被填回来。
                        // 已经落库，或等待期间又写了新的，就保持现在的输入框。
                        val userSaved = (error as? SendStopped)?.userSaved == true
                        val restore = !userSaved && !inputTouchedWhileSending
                        _state.update {
                            it.copy(
                                streamingText = "",
                                sending = false,
                                input = if (restore) text else it.input,
                            )
                        }
                        // 结果句已经在半截回复里时，宿主会确认这次判定。
                        // 取消会跳过下面的刷新，界面就会继续写着「下一次回复会补上」。
                        // 刷新再失败也不能换掉这次取消，否则读库异常会穿出协程把应用带崩。
                        TurnRecovery.keepCancellation(error) { refreshMemories() }
                    }
                _state.update {
                    // 用户这句话没落库就失败了：把刚清掉的草稿还回去，别让它凭空消失。
                    // 但等待期间用户又写了新的，就保留新的：盖掉等于把用户刚写的话弄丢。
                    val restore = outcome.error != null && !outcome.userSaved && !inputTouchedWhileSending
                    it.copy(
                        streamingText = "",
                        sending = false,
                        error = outcome.error,
                        trace = outcome.trace ?: it.trace,
                        input = if (restore) text else it.input,
                    )
                }
                refreshMemories()
            }
    }

    /**
     * 点一个宿主给出的规则行动：先结算落库，再在事务外发起一次叙述。
     *
     * 结算中与叙述中都禁用行动按钮；输入框草稿与正文保留。令牌过期或行动不可用时
     * 只提示已刷新，不指出隐藏前提。叙述失败不回滚结算，提示结果已保留。
     */
    fun act(offer: ActionOffer) {
        if (conversationId == 0L || _state.value.sending || _state.value.settling) return
        _state.update { it.copy(settling = true, error = null, playNotice = null, streamingText = "") }
        job = viewModelScope.launch { actionFlow.run(offer) }
    }

    fun stop() {
        job?.cancel()
    }

    /**
     * 写入状态或发起检定。模型回复不会走到这里。
     *
     * 聊天页不再调用 [PlayAction.SetEnabled]。库里原来开着的会话仍开着，没开过的也不改成真。
     * 界面不画开关，不代表这一轮突然不再注入已经开着的状态。
     * 结算没完成时再来一次直接丢掉，避免同一次判定被扣两遍。
     */
    @Suppress("TooGenericExceptionCaught")
    fun play(action: PlayAction) {
        if (conversationId == 0L || _state.value.sending || _state.value.settling) return
        if (action is PlayAction.SetEnabled) {
            val enabled = action.enabled
            if (_state.value.playEnabled != enabled) {
                viewModelScope.launch {
                    _state.update { it.copy(settling = true) }
                    try {
                        runner.host.chat.setPlayEnabled(conversationId, enabled)
                        refreshMemories()
                        _state.update { it.copy(playNotice = null) }
                    } catch (error: Exception) {
                        // 什么异常都要变成一条错误：漏出去的异常会当场把应用带崩。
                        _state.update { it.copy(error = error.message ?: PLAY_FAILED) }
                    } finally {
                        _state.update { it.copy(settling = false) }
                    }
                }
            }
        } else {
            val seed = conversationId xor _state.value.messages.size.toLong()
            val now = System.currentTimeMillis()
            val notice =
                if (action is PlayAction.Write) {
                    PlayCopy.wrote(action.path, action.value)
                } else {
                    PlayCopy.SETTLED
                }
            _state.update { it.copy(settling = true, error = null, playNotice = null) }
            viewModelScope.launch {
                try {
                    val error =
                        PlayActions.run(
                            store = runner.host.play,
                            conversationId = conversationId,
                            action = action,
                            seed = seed,
                            now = now,
                        )
                    refreshMemories()
                    if (error != null) {
                        _state.update { it.copy(error = error) }
                    } else {
                        _state.update { it.copy(playNotice = notice) }
                    }
                } catch (error: Exception) {
                    // 什么异常都要变成一条错误：漏出去的异常会当场把应用带崩。
                    _state.update { it.copy(error = error.message ?: PLAY_FAILED) }
                } finally {
                    _state.update { it.copy(settling = false) }
                }
            }
        }
    }

    /** 锁定之后，抽取不能把这条作废。再点一次解开。 */
    @Suppress("TooGenericExceptionCaught")
    fun lock(id: Long) {
        viewModelScope.launch {
            val fact = _state.value.memories.firstOrNull { it.id == id } ?: return@launch
            val next = if (fact.status == FactStatus.LOCKED) FactStatus.ACTIVE else FactStatus.LOCKED
            try {
                runner.host.memories.setStatus(id, next)
                refreshMemories()
            } catch (error: Exception) {
                // 锁定写不进去也要给一条错误，不能把异常抛出去把应用带崩。
                _state.update { it.copy(error = error.message ?: PLAY_FAILED) }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun conversationOf(characterId: Long): Long {
        val existing = runner.host.chat.observeConversations(characterId).first()
        val found = existing.firstOrNull()
        val id =
            if (found != null) {
                found.id
            } else {
                val created =
                    runner.host.chat.createConversation(
                        characterId,
                        card.name,
                        runner.host.settings.memoryEnabledByDefault(),
                    )
                val bookId = runner.host.books.idForCharacter(characterId)
                if (bookId != null) runner.host.bindings.bindWorldBook(created, bookId)
                created
            }
        // 会话 id 还没交给发送。开场白写完再返回，玩家的第一句才会接在它后面。
        // 写入失败不能把打开聊天的协程打崩：这条会话还是空的，下次打开可以再写。
        try {
            GreetingSeed.place(
                runner.host.chat,
                id,
                card,
                runner.host.settings.getUserName(),
                alreadyStarted = found?.activeLeafMessageId != null,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ignored: Exception) {
            _state.update { it.copy(error = GREETING_FAILED) }
        }
        return id
    }

    private suspend fun refreshMemories() {
        val memories = runner.host.memories.listVisible(conversationId)
        val conversation = runner.host.chat.conversation(conversationId)
        val snapshot = runner.host.play.read(conversationId)
        val records = snapshot.records
        val pending = snapshot.pendingChecks
        val check = if (pending.isNotEmpty()) pending.last() else snapshot.latestCheck
        val rows = PlaySheet.rows(snapshot.cells, snapshot.scene.keys)
        val checks = (pending + listOfNotNull(snapshot.latestCheck)).distinctBy { it.id }
        val contextTokens = runner.host.providers.firstEnabled()?.contextTokens ?: 0
        val recent = records.lastOrNull { it.kind == PlayRecordKind.ACTION }?.value?.takeIf { it.isNotBlank() }
        _state.update {
            it.copy(
                memories = memories,
                playEnabled = conversation?.playEnabled == true,
                sceneLabel = snapshot.scene.sceneLabel,
                actionOffers = ActionResolver.offers(snapshot),
                playRows = rows,
                checkText = check?.let(PlayCopy::checkLine),
                checkPending = pending.isNotEmpty(),
                journal = StoryJournal.sections(records, rows, snapshot.definition),
                checks = checks,
                contextTokens = contextTokens,
                recentOutcome = recent,
            )
        }
    }

    private suspend fun openTrace() {
        val messages = runner.host.chat.listMessages(conversationId)
        val ledger = runner.host.ledgers.latest(conversationId, Phase.MAIN)
        val stored = messages.lastOrNull { it.traceJson != null }?.traceJson?.let { InjectionTrace.fromJson(it) }
        val trace = ledger?.let { LedgerView.trace(it, messages) } ?: stored
        if (trace != null) _state.update { it.copy(trace = trace) }
    }

    private companion object {
        const val NOT_READY = "会话还没准备好，稍等一下再发。"
        const val GREETING_FAILED = "开场白没能写上。可以直接开始，退出后再进来会再试一次。"
        const val PLAY_FAILED = "这一步没能完成，稍后再试。"
    }
}
