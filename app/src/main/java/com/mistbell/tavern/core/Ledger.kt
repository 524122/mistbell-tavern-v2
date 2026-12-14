package com.mistbell.tavern.core

import kotlinx.serialization.Serializable

/**
 * 账本里的一条。历史段的 text 为空，只留消息 id 和摘要。
 *
 * 正文按引用存：会话一长，trace 里再抄一遍历史，库会重复膨胀。
 */
@Serializable
data class LedgerBody(
    val decision: String,
    val tokens: Int,
    val textHash: String,
    val messageId: Long?,
    val text: String?,
    val source: String,
)

/** 一条账本记录。字段拆开是为了构造参数停在阈值内。 */
@Serializable
data class LedgerEntry(
    val slot: String,
    val label: String,
    val kind: String,
    val body: LedgerBody,
)

/**
 * 一次模型调用的账本。
 *
 * digest 覆盖阶段、提示词摘要和每条的决定与正文摘要。
 * 抽取提示词进 EXTRACT 的 promptDigest，改一个字回放就会对不上。
 */
@Serializable
data class Ledger(
    val schema: Int,
    val phase: Phase,
    val promptDigest: String,
    val entries: List<LedgerEntry>,
    val digest: String,
)

object Ledgers {
    const val SCHEMA = 1

    const val INCLUDED = "included"

    const val DROPPED = "dropped"

    /** 世界书条目在这条路径上还没揭示。 */
    const val HIDDEN = "hidden"

    /** 事实的来源消息不在活跃路径上。 */
    const val INACTIVE = "inactive_branch"

    /** 状态只给玩家看，不进模型上下文。 */
    const val PLAYER_ONLY = "player_only"

    /** 历史消息超出上下文窗口，被挤到窗口外。 */
    const val TRUNCATED = "truncated"

    fun of(
        phase: Phase,
        promptDigest: String,
        entries: List<LedgerEntry>,
    ): Ledger {
        return Ledger(
            schema = SCHEMA,
            phase = phase,
            promptDigest = promptDigest,
            entries = entries,
            digest = digest(phase, promptDigest, entries),
        )
    }

    fun digest(
        phase: Phase,
        promptDigest: String,
        entries: List<LedgerEntry>,
    ): String {
        val body =
            buildString {
                append(phase.name)
                append('\n')
                append(promptDigest)
                append('\n')
                entries.forEach { entry -> append(line(entry)) }
            }
        return Digest.sha256(body)
    }

    private fun line(entry: LedgerEntry): String {
        val body = entry.body
        return entry.slot + "|" + entry.kind + "|" + body.decision + "|" + body.textHash + "\n"
    }
}
