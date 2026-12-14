package com.mistbell.tavern.data.prompt

import com.mistbell.tavern.core.Contribution
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.OrderedContributions
import com.mistbell.tavern.core.Slot

/**
 * 历史窗口：上下文装不下全部历史时，只留最新的连续后缀。
 *
 * 先扣掉其余已经决定注入的段落，剩下的额度从最新一条历史往前累加。
 * 装不下的旧消息记成截断，只进溯源，不进最终请求。
 * 这样长对话的早期原话才会真正离开直接历史，记忆评测才测得到召回。
 */
object HistoryWindow {
    const val LABEL = "超出上下文窗口"

    fun fit(
        ordered: OrderedContributions,
        contextTokens: Int,
    ): OrderedContributions {
        val positions = ordered.included.withIndex().filter { it.value.slot == Slot.HISTORY }
        if (positions.isEmpty()) return ordered
        val keepFrom = keepFrom(positions, remaining(ordered, contextTokens))
        val fitted =
            if (keepFrom == 0) {
                ordered
            } else {
                val droppedIndexes = positions.take(keepFrom).map { it.index }.toSet()
                val truncated = positions.take(keepFrom).map { truncated(it.value) }
                val included = ordered.included.filterIndexed { index, _ -> index !in droppedIndexes }
                OrderedContributions(included = included, dropped = ordered.dropped + truncated)
            }
        return fitted
    }

    private fun remaining(
        ordered: OrderedContributions,
        contextTokens: Int,
    ): Int {
        val usedElsewhere =
            ordered.included
                .filter { it.slot != Slot.HISTORY }
                .sumOf { TokenEstimator.estimate(it.piece.text) }
        return (contextTokens - usedElsewhere).coerceAtLeast(0)
    }

    /** 返回第一条留下的历史在 positions 里的下标；前面的全部截断。 */
    private fun keepFrom(
        positions: List<IndexedValue<Contribution>>,
        remaining: Int,
    ): Int {
        var used = 0
        var keepFrom = positions.size
        for (index in positions.indices.reversed()) {
            val tokens = TokenEstimator.estimate(positions[index].value.piece.text)
            if (used + tokens > remaining) break
            used += tokens
            keepFrom = index
        }
        return keepFrom
    }

    private fun truncated(item: Contribution): Contribution {
        return item.copy(
            fate =
                item.fate.copy(
                    included = false,
                    dropNote = LABEL,
                    decision = Ledgers.TRUNCATED,
                ),
        )
    }
}
