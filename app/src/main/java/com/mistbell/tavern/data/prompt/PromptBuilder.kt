package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.capability.AssemblyInput
import com.mistbell.tavern.capability.CardContributor
import com.mistbell.tavern.capability.HistoryContributor
import com.mistbell.tavern.capability.HistoryLine
import com.mistbell.tavern.capability.MemoryContributor
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.PlayPrompt
import com.mistbell.tavern.capability.PromptTuning
import com.mistbell.tavern.capability.StateContributor
import com.mistbell.tavern.capability.WorldBookContributor
import com.mistbell.tavern.core.Adjudicator
import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Ledger
import com.mistbell.tavern.core.OrderedContributions
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.worldbook.DropReason
import com.mistbell.tavern.data.worldbook.WorldBookReveal

/**
 * 一次装配的输入。
 *
 * 用请求对象而不是一长串参数：记忆、世界书和上下文长度都放在这里。
 */
data class PromptRequest(
    val card: CharacterCard,
    val history: List<MessageEntity>,
    val userInput: String,
    /** 宏上下文（昵称 + 卡字段）。历史消息不渲染。 */
    val macros: MacroContext,
    /** 这张卡的世界书；没有就是 null。 */
    val worldBook: WorldBook? = null,
    /** 模型上下文长度，世界书和记忆的预算按它算。 */
    val contextTokens: Int = ProviderEntity.DEFAULT_CONTEXT_TOKENS,
    /** 关掉时不注入记忆，装配结果与没有记忆的版本逐段相同。 */
    val memory: MemoryPrompt = MemoryPrompt(),
    /** 还没结算过时留空，不改变其余段。 */
    val play: PlayPrompt = PlayPrompt(),
)

/**
 * 装配一次对话的提示词，并记录注入溯源。
 *
 * 席位顺序：世界书（角色定义前）→ 角色设定 → 世界书（角色定义后）→ 系统提示 →
 * 对话示例 → 当前状态 / 判定 → 已知事实 / 早先原句 → 历史消息 → 后置指令 → 选项格式 → 本轮输入。
 * 没有记忆时，记忆那一席是空的，开和关的两份装配在其余段上相同。
 */
object PromptBuilder {
    fun build(request: PromptRequest): PromptAssembly {
        val input = inputOf(request)
        val contributions =
            CardContributor.contribute(input) +
                WorldBookContributor.contribute(input) +
                HistoryContributor.contribute(input) +
                StateContributor.contribute(input) +
                MemoryContributor.contribute(input)
        return render(Adjudicator.order(contributions), request.contextTokens)
    }

    private fun inputOf(request: PromptRequest): AssemblyInput {
        return AssemblyInput(
            card = request.card,
            history = request.history.map { HistoryLine(it.id, it.role, it.content) },
            userInput = request.userInput,
            macros = request.macros,
            worldBook = request.worldBook,
            tuning = PromptTuning(request.contextTokens, request.memory),
            play = request.play,
        )
    }

    private fun render(
        ordered: OrderedContributions,
        contextTokens: Int,
    ): PromptAssembly {
        val fitted = HistoryWindow.fit(ordered, contextTokens)
        val collector = PromptCollector()
        buckets(fitted.included).forEach { bucket -> writeBucket(collector, bucket) }
        fitted.dropped.forEach { item -> writeDropped(collector, item) }
        return PromptAssembly(collector.messages, InjectionTrace(collector.segments), LedgerView.main(fitted))
    }

    private fun writeBucket(
        collector: PromptCollector,
        bucket: List<Contribution>,
    ) {
        val first = bucket.first()
        if (first.piece.kind == WORLD_BOOK) {
            collector.addGroup(first.piece.role, bucket.map { bookEntry(it) })
        } else {
            bucket.forEach { item ->
                val piece = item.piece
                collector.add(piece.label, piece.source, SegmentKind.valueOf(piece.kind), piece.text, piece.role)
            }
        }
    }

    private fun buckets(included: List<Contribution>): List<List<Contribution>> {
        val groups = mutableListOf<MutableList<Contribution>>()
        included.forEach { item ->
            val current = groups.lastOrNull()
            if (current != null && sameWorldBook(current, item)) {
                current += item
            } else {
                groups += mutableListOf(item)
            }
        }
        return groups
    }

    private fun sameWorldBook(
        current: List<Contribution>,
        item: Contribution,
    ): Boolean {
        val head = current.first()
        return head.piece.kind == WORLD_BOOK && item.piece.kind == WORLD_BOOK && head.slot == item.slot
    }

    private fun writeDropped(
        collector: PromptCollector,
        item: Contribution,
    ) {
        val piece = item.piece
        if (piece.kind == WORLD_BOOK) {
            collector.addDropped(DroppedEntry(bookEntry(item), reasonOf(item.fate.dropNote)))
        } else {
            val note = item.fate.dropNote
            val label = if (note.isNullOrBlank()) piece.label else piece.label + " · " + note
            collector.addKeptOut(label, piece.source, SegmentKind.valueOf(piece.kind), piece.text)
        }
    }

    private fun bookEntry(item: Contribution): BookEntry {
        return BookEntry(item.piece.label, item.piece.source, item.piece.text, item.slot.name == "BEFORE_CHAR")
    }

    private fun reasonOf(note: String?): DropReason {
        return when (note) {
            OVER_BUDGET -> DropReason.OVER_BUDGET
            WorldBookReveal.LABEL -> DropReason.NOT_REVEALED
            else -> DropReason.STOPPED_AFTER_OVERFLOW
        }
    }

    private const val WORLD_BOOK = "WORLD_BOOK"
    private const val OVER_BUDGET = "超预算未注入"
}

/**
 * 一次装配的结果：给模型的消息 + 给人看的溯源。
 */
data class PromptAssembly(
    val messages: List<PromptMessage>,
    val trace: InjectionTrace,
    val ledger: Ledger,
)
