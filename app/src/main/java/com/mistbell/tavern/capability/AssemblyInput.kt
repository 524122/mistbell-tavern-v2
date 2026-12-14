package com.mistbell.tavern.capability

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.prompt.MacroContext

/** 一条已经落库的历史消息。核心不认识 Room 实体，只看 id、角色和正文。 */
data class HistoryLine(
    val id: Long,
    val role: String,
    val text: String,
)

/**
 * 一条还有效的事实。选择器只用这些字段，不碰数据库。
 *
 * rawText 留原话：正文里写了「已改为」或「不再」的，同类型里排前面。
 */
data class KnownFact(
    val id: Long,
    val type: String,
    val subject: String,
    val objectText: String,
    val rawText: String,
    /** 抽出这句话的那条消息。空表示旧数据说不清来源，仍算在当前路径上。 */
    val sourceMessageId: Long? = null,
)

/** 可供「早先原句」召回的一条。fromEnd 为 0 表示历史里最新的一条。 */
data class RecallCandidate(
    val messageId: Long,
    val text: String,
    val fromEnd: Int,
)

/**
 * 这一轮要不要注入记忆。
 *
 * 旧会话的开关是空的，按关处理，避免升级之后突然把空记忆块塞进提示词。
 */
data class MemoryPrompt(
    val enabled: Boolean = false,
    val facts: List<KnownFact> = emptyList(),
    val recall: List<RecallCandidate> = emptyList(),
    val excludedMessageIds: Set<Long> = emptySet(),
    /**
     * 活跃路径上的消息 id。空表示调用方没给路径，不过滤，避免把还没接上路径的测试全部变成泄漏。
     * 宿主装配时总会带上，哪怕这条路径还没有消息。
     */
    val activeMessageIds: Set<Long>? = null,
)

/** 世界书预算和记忆预算共用的上下文长度。 */
data class PromptTuning(
    val contextTokens: Int,
    val memory: MemoryPrompt = MemoryPrompt(),
)

/** 四个内置贡献者共用的输入。宏不单独占席位，渲染发生在贡献之前。 */
data class AssemblyInput(
    val card: CharacterCard,
    val history: List<HistoryLine>,
    val userInput: String,
    val macros: MacroContext,
    val worldBook: WorldBook?,
    val tuning: PromptTuning,
    /** 还没结算过的会话留空，提示词与没有玩法状态时逐段相同。 */
    val play: PlayPrompt = PlayPrompt(),
)
