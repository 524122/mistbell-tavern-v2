package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.data.interop.WorldBook

/** 一条命中条目为什么没进提示词。 */
enum class DropReason {
    /** 这条自己就装不进剩余预算。 */
    OVER_BUDGET,

    /** 前面有条目装不下，按"溢出即停"把排在它后面的也一起停了。 */
    STOPPED_AFTER_OVERFLOW,

    /** 角色在这条活跃路径上还不知道。不进匹配，也不占预算。 */
    NOT_REVEALED,
}

/** 被预算挤掉的条目：溯源里要能看出它是"命中了但没装下"，而不是"没命中"。 */
data class DroppedMatch(
    val match: WorldBookMatch,
    val reason: DropReason,
)

/** 预算筛选的结果。 */
data class WorldBookSelection(
    /** 注入顺序：insertion_order 升序，同 order 按 uid 升序。 */
    val included: List<WorldBookMatch>,
    val dropped: List<DroppedMatch>,
    val budgetTokens: Int,
    /** 实际扣掉的预算；ignoreBudget 条目不占预算，不计入。 */
    val usedTokens: Int,
)

/**
 * 世界书 token 预算。
 *
 * 口径对齐 FOUNDATION 里 world-info.js 的那几条：constant 先装，激活条目按 insertion_order
 * 降序消费，溢出即停，ignoreBudget 豁免。sticky 优先（新旧仓库都没做）不在这里。
 */
object WorldBookBudget {
    /** 酒馆 world_info_budget_percent 的默认值：上下文长度的 25%。 */
    const val DEFAULT_BUDGET_PERCENT = 25

    /** 预算关闭（percent ≤ 0）时用这个值表示不设上限。 */
    const val UNLIMITED = Int.MAX_VALUE

    private const val PERCENT_BASE = 100

    /** 预算消费顺序：constant 先装，再按 insertion_order 降序（高 order 优先占预算），同 order 按 uid。 */
    private val CONSUMPTION_ORDER =
        compareBy<WorldBookMatch> { !it.constant }
            .thenByDescending { it.entry.insertionOrder }
            .thenBy { it.entry.uid }

    /** 注入顺序：insertion_order 升序，同 order 按 uid 升序，保证同一本书每次装配结果稳定。 */
    private val INJECTION_ORDER =
        compareBy<WorldBookMatch> { it.entry.insertionOrder }.thenBy { it.entry.uid }

    /**
     * 这本书这一轮能用的 token 数。
     *
     * - percent ≤ 0：预算关闭，不设上限（酒馆 0=关闭）。
     * - 书级 token_budget 写了正数就再压一道：酒馆怎么用这个字段没核实，这里按"上限"处理，
     *   与百分比预算取较小者，绝不超过上下文占比。
     * - cap > 0 时再与绝对上限取较小者（酒馆 world_info_budget_cap，0=不封顶）。
     */
    fun budgetTokens(
        contextTokens: Int,
        book: WorldBook,
        percent: Int = DEFAULT_BUDGET_PERCENT,
        cap: Int = 0,
    ): Int {
        if (percent <= 0) return UNLIMITED
        val byPercent = contextTokens.toLong() * percent / PERCENT_BASE
        val byBook = book.tokenBudget?.takeIf { it > 0 }?.toLong() ?: byPercent
        val byCap = if (cap > 0) cap.toLong() else byPercent
        return minOf(byPercent, byBook, byCap).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /**
     * 按预算挑出能注入的条目。
     *
     * 消费顺序与注入顺序是两回事：预算按 constant 优先、insertion_order 降序扣，
     * 注入时再按 insertion_order 升序排（对齐酒馆 getSortedEntries 的同来源排序）。
     */
    fun select(
        matches: List<WorldBookMatch>,
        budgetTokens: Int,
    ): WorldBookSelection {
        val included = mutableListOf<WorldBookMatch>()
        val dropped = mutableListOf<DroppedMatch>()
        var used = 0
        var overflowed = false
        matches.sortedWith(CONSUMPTION_ORDER).forEach { match ->
            when {
                match.entry.ignoreBudget == true -> included += match
                overflowed -> dropped += DroppedMatch(match, DropReason.STOPPED_AFTER_OVERFLOW)
                used + match.tokens > budgetTokens -> {
                    overflowed = true
                    dropped += DroppedMatch(match, DropReason.OVER_BUDGET)
                }
                else -> {
                    used += match.tokens
                    included += match
                }
            }
        }
        return WorldBookSelection(included.sortedWith(INJECTION_ORDER), dropped, budgetTokens, used)
    }
}
