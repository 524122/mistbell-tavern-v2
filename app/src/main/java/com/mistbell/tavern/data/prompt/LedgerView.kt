package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Digest
import com.mistbell.tavern.core.Ledger
import com.mistbell.tavern.core.LedgerBody
import com.mistbell.tavern.core.LedgerEntry
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.OrderedContributions
import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.data.local.entity.MessageEntity

/**
 * 账本和溯源面板之间的转换。
 *
 * 历史段只存消息 id。回看时按 id 取正文，摘要对不上就显示原文已变更。
 */
object LedgerView {
    const val CHANGED = "原文已变更"

    fun main(ordered: OrderedContributions): Ledger {
        val entries = (ordered.included + ordered.dropped).map { entryOf(it) }
        val promptDigest = Digest.sha256(entries.joinToString("\n") { it.body.textHash })
        return Ledgers.of(Phase.MAIN, promptDigest, entries)
    }

    fun trace(
        ledger: Ledger,
        messages: List<MessageEntity>,
    ): InjectionTrace {
        val byId = messages.associateBy { it.id }
        val segments = ledger.entries.map { segmentOf(it, byId) }
        return InjectionTrace(segments)
    }

    private fun entryOf(item: Contribution): LedgerEntry {
        val piece = item.piece
        val history = piece.kind == "HISTORY"
        val label = if (item.fate.included) piece.label else piece.label + " · " + item.fate.dropNote.orEmpty()
        return LedgerEntry(
            slot = item.slot.name,
            label = label,
            kind = piece.kind,
            body =
                LedgerBody(
                    decision = decisionOf(item),
                    tokens = TokenEstimator.estimate(piece.text),
                    textHash = Digest.sha256(piece.text),
                    messageId = item.fate.messageId,
                    text = if (history) null else piece.text,
                    source = piece.source,
                ),
        )
    }

    private fun decisionOf(item: Contribution): String {
        return if (item.fate.included) Ledgers.INCLUDED else item.fate.decision ?: Ledgers.DROPPED
    }

    private fun segmentOf(
        entry: LedgerEntry,
        messages: Map<Long, MessageEntity>,
    ): PromptSegment {
        val body = entry.body
        val included = body.decision == Ledgers.INCLUDED
        return PromptSegment(
            label = entry.label,
            source = body.source,
            kind = runCatching { SegmentKind.valueOf(entry.kind) }.getOrDefault(SegmentKind.MEMORY),
            text = textOf(body, messages),
            tokens = body.tokens,
            injected = included,
        )
    }

    private fun textOf(
        body: LedgerBody,
        messages: Map<Long, MessageEntity>,
    ): String {
        val stored = body.text
        val message = body.messageId?.let { messages[it] }
        val lookedUp =
            if (message != null && Digest.sha256(message.content) == body.textHash) {
                message.content
            } else {
                CHANGED
            }
        return stored ?: lookedUp
    }
}
