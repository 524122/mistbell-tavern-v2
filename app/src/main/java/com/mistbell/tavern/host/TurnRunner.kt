package com.mistbell.tavern.host

import com.mistbell.tavern.capability.HistoryLine
import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.PlayPrompt
import com.mistbell.tavern.capability.RecallLines
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.playPromptOf
import com.mistbell.tavern.core.Effect
import com.mistbell.tavern.core.TurnEvent
import com.mistbell.tavern.core.TurnMachine
import com.mistbell.tavern.core.TurnState
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.memory.ExtractBatch
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemorySwitch
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.LedgerView
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptAssembly
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import com.mistbell.tavern.network.LlmRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 一轮发送要的输入。历史在外壳里现读，不让界面把快照传来传去。 */
data class SendRequest(
    val conversationId: Long,
    val characterId: Long,
    val card: CharacterCard,
    val text: String,
    /** 非空时表示这是已落库行动消息的后续叙述：不追加用户消息，也不重跑结算。 */
    val actionMessageId: Long? = null,
    /**
     * 非空时表示重新生成：沿用这条用户消息，不追加新消息。
     *
     * 叶节点要先退到这条消息上，新回复才会挂在它下面，成为旧回复的兄弟分支。
     * 旧回复留在库里，玩家随时能切回去。
     */
    val regenerateFromMessageId: Long? = null,
) {
    /**
     * 这一轮沿用哪条已落库的用户消息。
     *
     * 行动叙述与重新生成都复用库里那句话：不再写一条新的用户消息。
     */
    val existingUserId: Long
        get() = actionMessageId ?: regenerateFromMessageId ?: 0L
}

/** 行动叙述请求。行动消息已经在库里并位于活跃叶末尾。 */
data class NarrateRequest(
    val conversationId: Long,
    val characterId: Long,
    val card: CharacterCard,
    val actionMessageId: Long,
)

/** 已经结算并落库的行动只补一次叙述：不追加用户消息、不重掷、不重复扣费。 */
suspend fun TurnRunner.narrate(
    request: NarrateRequest,
    onExtracted: suspend () -> Unit = {},
    onPartial: (String) -> Unit,
): SendOutcome =
    send(
        SendRequest(
            conversationId = request.conversationId,
            characterId = request.characterId,
            card = request.card,
            text = "",
            actionMessageId = request.actionMessageId,
        ),
        onExtracted,
        onPartial,
    )

/** 一轮的结果。出错时 trace 为空，界面保留上一次的溯源。 */
data class SendOutcome(
    val trace: InjectionTrace? = null,
    val error: String? = null,
    /** 用户这句话有没有落库。没落库就失败时，界面要把草稿还回去。 */
    val userSaved: Boolean = false,
)

/**
 * 玩家点了停止。
 *
 * 用户消息可能还没落库。界面靠 [userSaved] 决定要不要把草稿还回去。
 * 这仍然是取消：调用方收到的不能换成保存失败。
 */
class SendStopped(
    val userSaved: Boolean,
    cause: CancellationException,
) : CancellationException(cause.message) {
    init {
        // JVM 的 CancellationException 没有带 cause 的构造器。原因挂在这里，停止仍然是取消。
        initCause(cause)
    }
}

/**
 * 跑一轮对话。
 *
 * 状态怎么转由 [TurnMachine] 决定，这里只执行它列出的副作用。
 * 取消时已经收到的回复仍然落库，不回滚用户刚写进去的那句。
 * 半截回复不消耗还在等待叙述的那一次；正常说完时结果句由宿主补进正文。
 */
class TurnRunner(
    val host: TurnHost,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val extractor = PhaseExtractor(host, scope, clock)

    @Suppress("TooGenericExceptionCaught")
    suspend fun send(
        request: SendRequest,
        onExtracted: suspend () -> Unit = {},
        onPartial: (String) -> Unit,
    ): SendOutcome {
        val existingUserId = request.existingUserId
        var draft: Draft? = null
        var failure: Throwable? = null
        try {
            // 选提供商和装配提示词自己也会失败：一个都没配、或者库读不出来。
            // 它们以前写在 try 之前，异常直接穿过调用方——界面只捕获取消，应用当场崩。
            val provider = host.providers.firstEnabled() ?: error(NO_PROVIDER)
            val assembled = assemble(request, provider, existingUserId)
            val started = Draft(request, provider, assembled.prompt, assembled.narratedChecks, existingUserId)
            draft = started
            drive(started, onPartial, onExtracted)
        } catch (error: CancellationException) {
            // 取消时已经读到的半截回复要留下。保存自己失败也不能把取消吞掉：界面靠它收尾。
            // 恢复再失败更不能换掉取消：取消是这一轮的主因。
            // 用户消息还没落库时，界面要把草稿还回去，所以把落库与否带在取消上。
            val current = draft
            val stopped = TurnRecovery.stopped(error, current != null && current.userId != 0L)
            TurnRecovery.keepCancellation(stopped) {
                current?.let { saveSettled(it, onExtracted) }
            }
        } catch (error: Exception) {
            // 除了取消，什么异常都要变成一条错误：界面只捕获取消，
            // 漏出去的异常（事务里的运行时异常也算）会当场把应用带崩。
            failure = error
        }
        val current = draft
        return when {
            current == null -> SendOutcome(error = TurnRecovery.reason(failure, SEND_FAILED))
            failure != null -> {
                // 中途失败：屏幕上已经读到的半截回复要留下，不能落库失败就凭空消失。
                // 保存自己再失败也只是这一轮没存成，不能把异常抛给界面把应用带崩。
                val recovery = TurnRecovery.keep { saveSettled(current, onExtracted) }
                // 回复已经落库时不能再报「没能存下来」：抽取没排上是另一回事。
                val lost =
                    when {
                        recovery != null -> " 半截回复没能存下来：" + TurnRecovery.reason(recovery, UNKNOWN)
                        current.enqueueFailure != null -> " 记忆抽取这次没排上，下一轮再试。"
                        else -> ""
                    }
                val reason = TurnRecovery.reason(failure, SEND_FAILED)
                SendOutcome(error = reason + lost, userSaved = current.userId != 0L)
            }
            else -> {
                // 能走到回读，用户那句话已经写进库。回读时再取消也要带上已落库：
                // 界面把不带这个标记的取消当成草稿还没发出去，会把已经送出的话填回输入框。
                val messages = TurnRecovery.readBack(host, request.conversationId, current.userId != 0L)
                if (messages.isFailure) {
                    val cause = TurnRecovery.reason(messages.exceptionOrNull(), UNKNOWN)
                    SendOutcome(error = TRACE_FAILED + "原因：" + cause, userSaved = true)
                } else {
                    val trace = LedgerView.trace(current.assembly.ledger, messages.getOrThrow())
                    SendOutcome(trace = trace, userSaved = true)
                }
            }
        }
    }

    private suspend fun drive(
        draft: Draft,
        onPartial: (String) -> Unit,
        onExtracted: suspend () -> Unit,
    ) {
        apply(draft, TurnEvent.Start(draft.assembly.ledger.digest), onPartial, onExtracted)
        apply(draft, TurnEvent.CallModel, onPartial, onExtracted)
        // 流能回到这里，说明模型正常结束，而不是玩家点了停止。
        draft.streamCompleted = true
        apply(draft, TurnEvent.Finish(DONE), onPartial, onExtracted)
        apply(draft, TurnEvent.Persist, onPartial, onExtracted)
    }

    private suspend fun apply(
        draft: Draft,
        event: TurnEvent,
        onPartial: (String) -> Unit,
        onExtracted: suspend () -> Unit,
    ) {
        val step = TurnMachine.reduce(draft.state, event)
        draft.state = step.state
        step.effects.forEach { effect -> runEffect(draft, effect, onPartial, onExtracted) }
    }

    private suspend fun runEffect(
        draft: Draft,
        effect: Effect,
        onPartial: (String) -> Unit,
        onExtracted: suspend () -> Unit,
    ) {
        when (effect) {
            Effect.PERSIST_USER ->
                if (draft.userId == 0L) {
                    draft.userId =
                        host.chat.appendMessage(
                            conversationId = draft.request.conversationId,
                            role = MessageRole.USER,
                            content = draft.request.text,
                            createdAt = clock(),
                        )
                }
            Effect.CALL_MODEL -> stream(draft, client(draft.provider), onPartial)
            Effect.PERSIST_ASSISTANT -> saveSettled(draft, onExtracted)
            Effect.PERSIST_LEDGER -> saveSettled(draft, onExtracted)
            Effect.ENQUEUE_PHASE -> saveSettled(draft, onExtracted)
        }
    }

    private suspend fun stream(
        draft: Draft,
        client: LlmClient,
        onPartial: (String) -> Unit,
    ) {
        val request = LlmRequest(draft.assembly.messages.map { LlmMessage(it.role, it.content) })
        client.stream(request).collect { chunk ->
            if (!chunk.done) {
                draft.partial += chunk.content
                onPartial(CheckNarration.preview(draft.partial, draft.narratedChecks))
                draft.state = TurnMachine.reduce(draft.state, TurnEvent.Chunk(chunk.content)).state
            }
        }
    }

    private suspend fun saveSettled(
        draft: Draft,
        onExtracted: suspend () -> Unit,
    ) {
        // 用户消息都没落库，这一轮就还没开始：取消或失败发生在落库之前，没有东西要留。
        if (draft.userId == 0L) return
        // 没有正文就不落助手消息：首段到达前点停止，或者网络一上来就失败，
        // 存一条空回复只会让聊天里多一个空白气泡，账本也没有对应的回复可指。
        // 正常说完才把判定结果句算进正文；半截回复不补句，但占位符不能原样入库。
        val narrated = draft.narratedChecks
        val text =
            if (draft.streamCompleted) {
                CheckNarration.settle(draft.partial, narrated)
            } else {
                CheckNarration.partial(draft.partial, narrated)
            }
        // 助手消息、账本和判定确认要么一起落库，要么一起不落：
        // 断在半路会留下「历史里有结果句、判定却还挂着」的状态，下一轮就讲第二遍。
        // 标志位等事务提交后才写回草稿：回滚之后重试必须重新插入，不能当成已经存过。
        var assistantId = draft.assistantId
        var ledgerSaved = draft.ledgerSaved
        host.transactions {
            // 收到的片段要有内容，清洗之后也得剩下正文：
            // 半截占位符洗完是空串，照插会留下一条空白气泡，账本也没有对应的回复可指。
            if (assistantId == 0L && draft.partial.isNotBlank() && text.isNotBlank()) {
                assistantId =
                    host.chat.appendMessage(
                        conversationId = draft.request.conversationId,
                        role = MessageRole.ASSISTANT,
                        content = text,
                        traceJson = draft.assembly.trace.toJson(),
                        createdAt = clock(),
                    )
            }
            if (!ledgerSaved && assistantId != 0L) {
                host.ledgers.save(
                    conversationId = draft.request.conversationId,
                    turnId = draft.userId,
                    ledger = draft.assembly.ledger,
                    variantMessageId = assistantId,
                    createdAt = clock(),
                )
                val options = StoryOptions.parse(text)
                if (options.attempted) {
                    host.ledgers.save(
                        conversationId = draft.request.conversationId,
                        turnId = draft.userId,
                        ledger = StoryOptions.ledger(options),
                        variantMessageId = assistantId,
                        createdAt = clock(),
                    )
                }
                ledgerSaved = true
            }
            // 停下来的半截回复也会进这个函数，只为把已收到的文字留下。
            // 确认看的是界面上看得见的正文和判定 id。选项块没写完时，标记后面的占位符玩家看不见。
            // 确认挂在助手消息上：同一行动另一片回复叶没有这条确认，仍会重讲同一结果。
            if (assistantId != 0L && narrated.isNotEmpty()) {
                val acked =
                    CheckNarration
                        .coveredIds(draft.partial, narrated, appendMissing = draft.streamCompleted)
                        .toList()
                if (acked.isNotEmpty()) {
                    host.play.acknowledgeNarration(draft.request.conversationId, acked, assistantId, clock())
                }
            }
        }
        draft.assistantId = assistantId
        draft.ledgerSaved = ledgerSaved
        // 抽取排队失败不影响这一轮：回复已经落库，不能报成「没能存下来」。
        // 失败记在草稿上，下一轮还能再排。
        draft.enqueueFailure = TurnRecovery.bestEffort { enqueueIfDue(draft, onExtracted) }
    }

    private suspend fun enqueueIfDue(
        draft: Draft,
        onExtracted: suspend () -> Unit,
    ) {
        // 关着的会话、以及迁移后开关仍为空的旧会话，都不排抽取，避免多打一次模型。
        // 批次只沿活跃路径数。整表凑满 3 条会把弃支算进来，事实又标成这批最后一条用户消息。
        val enabled =
            draft.userId != 0L &&
                !draft.enqueued &&
                // 重新生成不重新抽取：这一轮的事实已经抽过一次，再抽一遍会写重。
                draft.request.regenerateFromMessageId == null &&
                MemorySwitch.on(host.chat.conversation(draft.request.conversationId)?.memoryEnabled)
        val messages = if (enabled) host.chat.listActivePath(draft.request.conversationId) else emptyList()
        val batch = if (enabled) ExtractBatch.latest(messages) else null
        if (batch == null) return
        draft.enqueued = true
        extractor.enqueue(
            ExtractJob(
                conversationId = draft.request.conversationId,
                batch = batch,
                turnId = draft.userId,
                onDone = onExtracted,
            ),
        )
    }

    private suspend fun assemble(
        request: SendRequest,
        provider: ProviderEntity,
        existingUserId: Long = 0L,
    ): Assembled {
        val active = host.chat.listActivePath(request.conversationId)
        val last = active.lastOrNull()
        if (existingUserId != 0L && last?.id != existingUserId) {
            error(if (request.regenerateFromMessageId != null) REGENERATE_MOVED else ACTION_MOVED)
        }
        val history = if (existingUserId != 0L) active.dropLast(1) else active
        val input = if (existingUserId != 0L) last?.content.orEmpty() else request.text
        val conversation = host.chat.conversation(request.conversationId)
        val enabled = MemorySwitch.on(conversation?.memoryEnabled)
        val stored = if (enabled) host.memories.listAll(request.conversationId) else emptyList()
        val bound = host.bindings.worldBookId(request.conversationId)
        val book = bound?.let { host.books.getById(it) } ?: host.books.getForCharacter(request.characterId)
        val visible = stored.filter { it.status != FactStatus.SUPERSEDED }
        val sheet = playOf(request.conversationId, conversation?.playEnabled == true)
        val prompt =
            PromptBuilder.build(
                PromptRequest(
                    card = request.card,
                    history = history,
                    userInput = input,
                    macros = MacroContext.of(request.card, host.settings.getUserName()),
                    worldBook = book,
                    contextTokens = provider.contextTokens,
                    memory =
                        MemoryPrompt(
                            enabled = enabled,
                            facts =
                                visible.map { fact ->
                                    KnownFact(
                                        id = fact.id,
                                        type = fact.type,
                                        subject = fact.subject,
                                        objectText = fact.objectText,
                                        rawText = fact.rawText,
                                        sourceMessageId = fact.sourceMessageId,
                                    )
                                },
                            recall =
                                RecallLines.from(
                                    history.map { line ->
                                        HistoryLine(line.id, line.role, StoryOptions.spoken(line.role, line.content))
                                    },
                                ),
                            excludedMessageIds =
                                stored
                                    .filter { it.status == FactStatus.SUPERSEDED }
                                    .mapNotNull { it.sourceMessageId }
                                    .toSet(),
                            activeMessageIds = history.map { it.id }.toSet(),
                        ),
                    play = sheet.prompt,
                ),
            )
        return Assembled(prompt, sheet.narratedChecks)
    }

    /**
     * 这一轮带上哪些场景、状态与待叙述判定。折叠一次，界面与提示词看同一份结果。
     *
     * 绑定了故事且场景可判定的会话：带场景名、故事定义的状态键与全部未叙述判定。
     * 绑定存在但场景冲突或版本不可用时：不猜场景，只把已经落下的状态与判定按原样交出去。
     * 旧会话玩法开着：仍按旧语义注入内置状态表，与没有故事绑定之前一致。
     * 关掉玩法的旧会话挂着的待叙述判定：只注入已经落下的结果，不补默认状态，也不再掷、不再扣。
     */
    private suspend fun playOf(
        conversationId: Long,
        enabled: Boolean,
    ): PromptPlay {
        val snapshot = host.play.read(conversationId)
        return PromptPlay(playPromptOf(snapshot, enabled), snapshot.pendingChecks)
    }

    private fun client(provider: ProviderEntity): LlmClient {
        val apiKey = host.providers.apiKey(provider.id)
        if (apiKey.isNullOrBlank()) error(NO_KEY)
        return LlmClient(host.httpClient, provider.baseUrl, provider.model, apiKey)
    }

    private class PromptPlay(
        val prompt: PlayPrompt,
        val narratedChecks: List<StoredCheck>,
    )

    private class Assembled(
        val prompt: PromptAssembly,
        val narratedChecks: List<StoredCheck>,
    )

    private class Draft(
        val request: SendRequest,
        val provider: ProviderEntity,
        val assembly: PromptAssembly,
        val narratedChecks: List<StoredCheck>,
        initialUserId: Long = 0L,
    ) {
        var state: TurnState = TurnState.Idle
        var partial: String = ""
        var userId: Long = initialUserId
        var assistantId: Long = 0
        var ledgerSaved: Boolean = false
        var enqueued: Boolean = false

        /** 模型流正常结束才为真。点停止时回复仍落库，但这轮还没把判定叙述完。 */
        var streamCompleted: Boolean = false

        /** 抽取排队失败的原因。回复已经落库，这只是没排上抽取，不是这一轮失败。 */
        var enqueueFailure: Throwable? = null
    }

    private companion object {
        const val NO_PROVIDER = "还没有配置模型提供商，先去设置里加一个。"
        const val SEND_FAILED = "这一轮没能发出去，稍后再试。"
        const val TRACE_FAILED = "这一轮已经发出去了，但注入溯源没能读出来。"
        const val UNKNOWN = "原因不明"
        const val NO_KEY = "这个提供商还没有填 API key。"
        const val DONE = "done"
        const val ACTION_MOVED = "这个行动已经不在当前分支的末尾，已刷新。"
        const val REGENERATE_MOVED = "这句话已经不在当前分支的末尾，已刷新。"
    }
}
