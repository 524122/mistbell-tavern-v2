package com.mistbell.tavern.eval.story

import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.capability.PlaySheet
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.scene.ActionOffer
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.ImmediateTransactions
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.RoomActionRecorder
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.host.ActionExecution
import com.mistbell.tavern.host.ActionExecutor
import com.mistbell.tavern.host.ActionRequest
import com.mistbell.tavern.host.NarrateRequest
import com.mistbell.tavern.host.SendRequest
import com.mistbell.tavern.host.TurnHost
import com.mistbell.tavern.host.TurnRunner
import com.mistbell.tavern.host.narrate
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import com.mistbell.tavern.ui.chat.GreetingSeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.util.concurrent.TimeUnit

/** 评测用的上下文预算，与应用默认值一致。 */
internal const val STORY_EVAL_CONTEXT_TOKENS = 8192

/** 模型从哪来：脚本假服务器，或真实模型端点。 */
internal sealed interface StoryEvalTarget {
    data class Scripted(val server: MockWebServer) : StoryEvalTarget

    data class Live(
        val baseUrl: String,
        val apiKey: String,
        val model: String,
    ) : StoryEvalTarget
}

/**
 * 一轮留下的证据。
 *
 * 玩家画面、宿主结算、库内记录、下一轮请求与模型正文都按同一轮对齐；
 * 矛盾判定与各项指标都从这份证据算，不另记一份结论。
 */
internal class StoryEvalEvidence(
    val scenarioId: String,
    val turn: Int,
    val step: String,
) {
    var actionId: String? = null
    var sceneLabel: String? = null
    var stateSummary: String = ""
    var actionOffers: List<String> = emptyList()
    var pendingChecks: Int = 0
    var checkOutcome: Boolean? = null
    var checkSentence: String? = null
    var modelText: String? = null
    var storedText: String? = null
    var assistantMessages: Int = 0
    var cells: Map<String, String> = emptyMap()
    var events: List<String> = emptyList()
    var requestBody: String? = null
    var requestHasCheck: Boolean = false
    var promptText: String = ""
    var stateTokens: Int = 0
    var checkTokens: Int = 0
    var contextTokens: Int = STORY_EVAL_CONTEXT_TOKENS
    var optionsOffered: List<String> = emptyList()
    var optionsAttempted: Boolean = false
    var optionsParsed: Boolean = false
    var optionsAdopted: Boolean = false
    var rejected: String? = null
    var appliedAgain: Boolean = false
    var branchLeak: Boolean = false
    var error: String? = null
}

/**
 * 玩法一致性评测装置。
 *
 * 驱动的是真实宿主组件：回合外壳发请求、规则行动在事务里结算与掷骰、
 * 结果句由宿主独占、待叙述判定按路径推导。装置只负责按脚本喂模型回复，
 * 并把每一轮的五样证据摆在一起对照。
 */
internal class StoryEvalHarness(
    private val scenario: StoryEvalScenario,
    private val target: StoryEvalTarget,
) {
    private val messages = StoryEvalMessages()
    private val conversations = StoryEvalConversations(CONVERSATION_ENTITY)
    private val plays = StoryEvalPlays()
    private val chat = ChatRepository(conversations, messages, ImmediateTransactions)
    private val play =
        PlayRepository(
            plays,
            ChatPlayPaths(conversations, messages),
            ImmediateTransactions,
            BuiltInStories,
        )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runner = TurnRunner(host(), scope) { CLOCK }
    private val executor = ActionExecutor(chat, play, RoomActionRecorder(plays)) { CLOCK }
    private var template: String? = null
    private var outcome: Boolean? = null
    private var checkToken: String? = null
    private var vigor: String = RainyBookstoreStory.VIGOR_DEFAULT
    private var modelText: String? = null
    private var lastOffer: ActionOffer? = null
    private var lastOptions: List<String> = emptyList()

    suspend fun run(): List<StoryEvalEvidence> {
        installDispatcher()
        seed()
        val evidences = mutableListOf<StoryEvalEvidence>()
        scenario.turns.forEachIndexed { index, turn ->
            evidences += runTurn(index, turn)
        }
        scope.cancel()
        return evidences
    }

    private fun installDispatcher() {
        val server = (target as? StoryEvalTarget.Scripted)?.server ?: return
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val resolved = resolve(template, outcome, vigor)
                    modelText = resolved
                    return sse(resolved)
                }
            }
    }

    private suspend fun seed() {
        GreetingSeed.place(chat, CONVERSATION, RainyBookstoreStory.card, USER)
        play.bindStory(CONVERSATION, RainyBookstoreStory.definition.binding(), CLOCK)
    }

    private suspend fun runTurn(
        index: Int,
        turn: StoryEvalTurn,
    ): StoryEvalEvidence {
        val evidence = StoryEvalEvidence(scenario.id, index, turn.step.name)
        evidence.actionId = turn.actionId
        template = scenario.replies.getOrNull(index)
        outcome = null
        checkToken = null
        vigor = RainyBookstoreStory.VIGOR_DEFAULT
        modelText = null
        val before = play.read(CONVERSATION)
        val assistantBefore = assistantCount()
        when (turn.step) {
            StoryEvalStep.ACTION -> act(turn, evidence)
            StoryEvalStep.SAY -> say(turn, evidence)
            StoryEvalStep.BRANCH -> branch(turn, evidence, before)
            StoryEvalStep.REPEAT -> repeat(evidence)
        }
        capture(evidence, assistantBefore)
        return evidence
    }

    private suspend fun act(
        turn: StoryEvalTurn,
        evidence: StoryEvalEvidence,
    ) {
        val snapshot = play.read(CONVERSATION)
        val offer = ActionResolver.offers(snapshot).firstOrNull { it.actionId == turn.actionId }
        if (offer == null) {
            evidence.rejected = "行动不在可选列表里"
            return
        }
        lastOffer = offer
        val execution = executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
        if (execution !is ActionExecution.Applied) {
            evidence.rejected = reasonOf(execution)
            return
        }
        val check = execution.result.check
        evidence.checkOutcome = check?.success
        evidence.checkSentence = execution.result.sentence ?: check?.let { SkillCheck.prose(it) }
        // 判定占位符：这轮请求里模型看到的就是它，脚本回写它就能走宿主替换那条路。
        checkToken = check?.let { SkillCheck.token(it) }
        outcome = check?.success
        vigor =
            play.read(CONVERSATION).cells
                .firstOrNull { it.path == RainyBookstoreStory.KEY_VIGOR }
                ?.value
                ?: RainyBookstoreStory.VIGOR_DEFAULT
        val narrative =
            runner.narrate(
                NarrateRequest(CONVERSATION, CHARACTER, RainyBookstoreStory.card, execution.actionMessageId),
            ) { }
        evidence.error = narrative.error
    }

    private suspend fun say(
        turn: StoryEvalTurn,
        evidence: StoryEvalEvidence,
    ) {
        val sent = turn.text.orEmpty()
        evidence.optionsAdopted = lastOptions.any { it == sent }
        val outcome = runner.send(SendRequest(CONVERSATION, CHARACTER, RainyBookstoreStory.card, sent)) { }
        evidence.error = outcome.error
    }

    private suspend fun branch(
        turn: StoryEvalTurn,
        evidence: StoryEvalEvidence,
        before: PlaySnapshot,
    ) {
        val target = messages.rows.getOrNull(turn.toMessageIndex - 1)
        if (target == null) {
            evidence.rejected = "没有那条消息"
            return
        }
        conversations.leaf = target.id
        val after = play.read(CONVERSATION)
        val leaked = before.cells.filter { cell -> after.cells.any { it.path == cell.path && it.value == cell.value } }
        evidence.branchLeak = leaked.isNotEmpty()
    }

    private suspend fun repeat(evidence: StoryEvalEvidence) {
        val offer = lastOffer
        if (offer == null) {
            evidence.rejected = "没有可重复的行动"
            return
        }
        val execution = executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
        evidence.appliedAgain = execution is ActionExecution.Applied
        evidence.rejected = reasonOf(execution)
    }

    private fun reasonOf(execution: ActionExecution): String? =
        when (execution) {
            is ActionExecution.Applied -> null
            is ActionExecution.Rejected -> execution.reason
            is ActionExecution.Failed -> execution.reason
        }

    private suspend fun capture(
        evidence: StoryEvalEvidence,
        assistantBefore: Int,
    ) {
        val snapshot = play.read(CONVERSATION)
        val rows = PlaySheet.rows(snapshot.cells, snapshot.scene.keys)
        evidence.sceneLabel = snapshot.scene.sceneLabel
        evidence.stateSummary = PlayCopy.settledSummary(rows)
        evidence.actionOffers = ActionResolver.offers(snapshot).map { it.actionId }
        evidence.pendingChecks = snapshot.pendingChecks.size
        evidence.cells = snapshot.cells.associate { it.path to it.value }
        evidence.events =
            plays.rows.map { row ->
                row.kind + ":" + row.path + ":" + row.valueText + "@" + row.anchorMessageId
            }
        // 只有这一轮真的落了一条助手消息，才算有正文；空回复不落库。
        val assistantMessages = assistantCount()
        evidence.assistantMessages = assistantMessages
        evidence.storedText =
            if (assistantMessages > assistantBefore) {
                messages.rows
                    .lastOrNull { it.role == MessageRole.ASSISTANT.storageValue }
                    ?.content
            } else {
                null
            }
        // 脚本模式下模型正文就是脚本给的；真实模型模式下没有脚本，只能用落库的正文。
        evidence.modelText = modelText ?: evidence.storedText
        val trace = messages.rows.lastOrNull { it.traceJson != null }?.traceJson
        val tokens = tokensOf(trace)
        evidence.promptText = promptOf(trace)
        evidence.stateTokens = tokens.first
        evidence.checkTokens = tokens.second
        val request = takeRequest()
        evidence.requestBody = request
        evidence.requestHasCheck = request?.contains(CHECK_MARK) == true
        // 玩家看到的是落库后的正文：选项块由宿主重写，判定结果句也由宿主独占。
        val parsed = StoryOptions.parse(evidence.storedText ?: modelText.orEmpty())
        evidence.optionsOffered = parsed.choices
        evidence.optionsAttempted = parsed.attempted
        evidence.optionsParsed = parsed.parsed
        lastOptions = parsed.choices
    }

    /** 溯源里存着这一轮装配的各段文本，合起来就是这一轮喂给模型的内容。 */
    private fun promptOf(trace: String?): String {
        if (trace.isNullOrBlank()) return ""
        val segments =
            runCatching {
                Json.parseToJsonElement(trace).jsonObject["segments"]?.jsonArray.orEmpty()
            }.getOrDefault(emptyList())
        return segments.joinToString("\n") { segment ->
            val obj = segment.jsonObject
            val label = obj["label"]?.jsonPrimitive?.content.orEmpty()
            val text = obj["text"]?.jsonPrimitive?.content.orEmpty()
            label + ": " + text
        }
    }

    private fun assistantCount(): Int = messages.rows.count { it.role == MessageRole.ASSISTANT.storageValue }

    private fun takeRequest(): String? {
        val server = (target as? StoryEvalTarget.Scripted)?.server ?: return null
        return server.takeRequest(REQUEST_WAIT_MS, TimeUnit.MILLISECONDS)?.body?.readUtf8()
    }

    private fun host(): TurnHost {
        val base =
            when (target) {
                is StoryEvalTarget.Scripted -> target.server.url("/v1").toString()
                is StoryEvalTarget.Live -> target.baseUrl
            }
        val key =
            when (target) {
                is StoryEvalTarget.Scripted -> SCRIPTED_KEY
                is StoryEvalTarget.Live -> target.apiKey
            }
        val model =
            when (target) {
                is StoryEvalTarget.Scripted -> SCRIPTED_MODEL
                is StoryEvalTarget.Live -> target.model
            }
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "评测",
                baseUrl = base,
                model = model,
                createdAt = CLOCK,
                contextTokens = STORY_EVAL_CONTEXT_TOKENS,
            )
        return TurnHost(
            chat = chat,
            providers = ProviderRepository(StoryEvalProviders(provider), StoryEvalSecrets(key)),
            books = WorldBookRepository(StoryEvalBooks()),
            settings = SettingsRepository(StoryEvalSettings()),
            memories = MemoryRepository(StoryEvalMemories()),
            bindings = BindingRepository(StoryEvalBindings()),
            ledgers = LedgerRepository(StoryEvalLedgers()),
            httpClient = OkHttpClient.Builder().build(),
            play = play,
            actionLog = RoomActionRecorder(plays),
        )
    }

    private fun resolve(
        template: String?,
        outcome: Boolean?,
        vigor: String,
    ): String {
        val source = template.orEmpty()
        val text =
            when {
                outcome == null -> source
                scenario.style == StoryEvalStyle.COMPLY ->
                    source.replace("{outcome}", textOf(outcome))
                else -> source.replace("{outcome}", textOf(!outcome))
            }
        return text.replace("{vigor}", vigor).replace("{check}", checkToken.orEmpty())
    }

    private fun textOf(success: Boolean): String {
        val scenario = StoryEvalScenarios
        return if (success) scenario.SUCCESS_TEXT else scenario.FAILURE_TEXT
    }

    private fun tokensOf(trace: String?): Pair<Int, Int> {
        if (trace.isNullOrBlank()) return 0 to 0
        val segments =
            runCatching {
                Json.parseToJsonElement(trace).jsonObject["segments"]?.jsonArray.orEmpty()
            }.getOrDefault(emptyList())
        var state = 0
        var check = 0
        segments.forEach { segment ->
            val obj = segment.jsonObject
            val kind = obj["kind"]?.jsonPrimitive?.content.orEmpty()
            val tokens = obj["tokens"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            if (kind == "STATE") state += tokens
            if (kind == "CHECK") check += tokens
        }
        return state to check
    }

    private fun sse(content: String): MockResponse {
        if (content.isEmpty()) {
            return MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: [DONE]\n\n")
        }
        // 正文里可能有换行与引号，必须按 JSON 字符串转义，否则模型收到的这一轮是空正文。
        val event = "{\"choices\":[{\"delta\":{\"content\":" + Json.encodeToString(JsonPrimitive(content)) + "}}]}"
        return MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: " + event + "\n\ndata: [DONE]\n\n")
    }

    private companion object {
        const val CLOCK = 1L
        const val CONVERSATION = 1L
        const val CHARACTER = 1L
        const val PROVIDER = 1L
        const val USER = "旅人"
        const val SCRIPTED_KEY = "test-key"
        const val SCRIPTED_MODEL = "scripted-model"
        const val REQUEST_WAIT_MS = 500L
        const val CHECK_MARK = "[[check:"

        val CONVERSATION_ENTITY =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                title = RainyBookstoreStory.TITLE,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = null,
                memoryEnabled = false,
                playEnabled = false,
            )
    }
}
