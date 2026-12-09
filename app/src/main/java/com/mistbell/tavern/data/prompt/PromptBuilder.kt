package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookPosition
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.worldbook.ScanMessage
import com.mistbell.tavern.data.worldbook.WorldBookBudget
import com.mistbell.tavern.data.worldbook.WorldBookMatch
import com.mistbell.tavern.data.worldbook.WorldBookMatcher
import com.mistbell.tavern.data.worldbook.WorldBookScan

/**
 * 一次装配的输入。
 *
 * 用请求对象而不是一长串参数：M3 还要往里加记忆段，参数列表只会越滚越长。
 */
data class PromptRequest(
    val card: CharacterCard,
    val history: List<MessageEntity>,
    val userInput: String,
    /** 宏上下文（昵称 + 卡字段）；渲染范围见 [PromptBuilder]。 */
    val macros: MacroContext,
    /** 这张卡的世界书；没有就是 null。 */
    val worldBook: WorldBook? = null,
    /** 模型上下文长度，世界书预算按它算。 */
    val contextTokens: Int = ProviderEntity.DEFAULT_CONTEXT_TOKENS,
)

/**
 * 装配一次对话的提示词，并记录注入溯源。
 *
 * 顺序按酒馆的语义来：世界书（角色定义前）→ 角色设定 → 世界书（角色定义后）→ 系统提示 →
 * 对话示例 → 历史消息 → post_history_instructions（酒馆就是落在历史之后）→ 本轮输入。
 *
 * 宏渲染的范围：卡字段、世界书条目内容、本轮输入。历史消息不渲染——
 * 库里存的是当时已经渲染过的文本，再替换一次会改写用户说过的话。
 */
object PromptBuilder {
    /** M2 只支持这两个位置；其余一律按"角色定义后"兜底，并在溯源里标出来。 */
    private val SUPPORTED_POSITIONS = setOf(WorldBookPosition.BEFORE_CHAR, WorldBookPosition.AFTER_CHAR)

    fun build(request: PromptRequest): PromptAssembly {
        val collector = PromptCollector()
        val card = request.card
        val cardSource = "角色卡：" + card.name
        val book = worldBookOf(request)

        collector.addGroup(PromptRoles.SYSTEM, book.beforeCharacter)

        val persona =
            joinNonBlank(
                render(card.description, request),
                render(card.personality, request),
                render(card.scenario, request),
            )
        if (persona.isNotBlank()) {
            collector.add("角色设定", cardSource, SegmentKind.CHARACTER, persona, PromptRoles.SYSTEM)
        }

        collector.addGroup(PromptRoles.SYSTEM, book.afterCharacter)

        val systemPrompt = render(card.systemPrompt, request)
        if (systemPrompt.isNotBlank()) {
            collector.add("系统提示", cardSource, SegmentKind.SYSTEM, systemPrompt, PromptRoles.SYSTEM)
        }
        val example = render(card.exampleMessage, request)
        if (example.isNotBlank()) {
            collector.add("对话示例", cardSource, SegmentKind.EXAMPLE, example, PromptRoles.SYSTEM)
        }

        request.history.forEach { message ->
            collector.add("历史消息", "会话记录", SegmentKind.HISTORY, message.content, roleOf(message.role))
        }

        val postHistory = render(card.postHistoryInstructions, request)
        if (postHistory.isNotBlank()) {
            collector.add("后置指令", cardSource, SegmentKind.POST_HISTORY, postHistory, PromptRoles.SYSTEM)
        }

        val input = render(request.userInput, request)
        if (input.isNotBlank()) {
            collector.add("本轮输入", "用户", SegmentKind.USER, input, PromptRoles.USER)
        }

        book.dropped.forEach { collector.addDropped(it) }

        return PromptAssembly(collector.messages, InjectionTrace(collector.segments))
    }

    /**
     * 触发世界书并按预算筛一遍，分成"角色定义前 / 角色定义后 / 没注入"三组。
     *
     * 预算按渲染后的文本算：{{description}} 这类宏展开后可能比原文长得多，
     * 按原文估会把上下文撑爆。
     */
    private fun worldBookOf(request: PromptRequest): WorldBookParts {
        val book = request.worldBook ?: return WorldBookParts(emptyList(), emptyList(), emptyList())
        val matches = WorldBookMatcher.match(book, scanOf(request))
        val texts = matches.associate { it.entry to render(it.entry.content, request) }
        val sized = matches.map { it.copy(tokens = TokenEstimator.estimate(texts.getValue(it.entry))) }
        val budget = WorldBookBudget.budgetTokens(request.contextTokens, book)
        val selection = WorldBookBudget.select(sized, budget)
        val included = selection.included.map { bookEntryOf(book, it, texts.getValue(it.entry)) }
        val dropped =
            selection.dropped.map {
                DroppedEntry(bookEntryOf(book, it.match, texts.getValue(it.match.entry)), it.reason)
            }
        return WorldBookParts(
            beforeCharacter = included.filter { it.beforeCharacter },
            afterCharacter = included.filterNot { it.beforeCharacter },
            dropped = dropped,
        )
    }

    private fun bookEntryOf(
        book: WorldBook,
        match: WorldBookMatch,
        text: String,
    ): BookEntry {
        val entry = match.entry
        val trigger = if (match.constant) "常驻" else "命中：" + match.matchedKeys.joinToString("、")
        // 非 0/1 的位置（作者注释、@D、示例消息顶/底、outlet）M2 都不支持：
        // 按"角色定义后"注入并在溯源里标出来，不静默丢掉。
        val unsupported = entry.positionNumeric != null && entry.position !in SUPPORTED_POSITIONS
        val label = if (unsupported) "世界书 · 原位置 " + entry.positionNumeric + " 暂不支持" else "世界书"
        return BookEntry(
            label = label,
            source = "世界书：" + book.name.ifBlank { "未命名" } + " · " + trigger,
            text = text,
            beforeCharacter = entry.position == WorldBookPosition.BEFORE_CHAR,
        )
    }

    /**
     * 世界书的扫描文本：历史消息按原文，本轮输入按渲染后的文本。
     *
     * 本轮输入先渲染再扫：用户写 {{user}} 时，以昵称为键的条目应当命中。
     */
    private fun scanOf(request: PromptRequest): WorldBookScan {
        val input = render(request.userInput, request)
        val current = if (input.isBlank()) emptyList() else listOf(ScanMessage(request.macros.userName, input))
        val history =
            request.history.map { message ->
                val name =
                    when (MessageRole.fromStorage(message.role)) {
                        MessageRole.ASSISTANT -> request.card.name
                        MessageRole.USER -> request.macros.userName
                        MessageRole.SYSTEM -> ""
                    }
                ScanMessage(name = name, text = message.content)
            }
        return WorldBookScan(history + current)
    }

    private fun render(
        text: String,
        request: PromptRequest,
    ): String {
        return MacroEngine.render(text, request.macros).text
    }

    private fun roleOf(stored: String): String =
        when (MessageRole.fromStorage(stored)) {
            MessageRole.ASSISTANT -> PromptRoles.ASSISTANT
            MessageRole.SYSTEM -> PromptRoles.SYSTEM
            MessageRole.USER -> PromptRoles.USER
        }

    private fun joinNonBlank(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString("\n\n")
}

/**
 * 一次装配的结果：给模型的消息 + 给人看的溯源。
 */
data class PromptAssembly(
    val messages: List<PromptMessage>,
    val trace: InjectionTrace,
)
