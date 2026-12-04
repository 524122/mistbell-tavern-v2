package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 世界书预算的回归：constant 先装、order 降序消费、溢出即停、ignoreBudget 豁免、预算口径。
 */
class WorldBookBudgetTest {
    @Test
    fun consumesConstantFirstThenHigherOrder() {
        val matches =
            listOf(
                candidate(1, tokens = 10, order = 100),
                candidate(2, tokens = 10, order = 200, constant = true),
                candidate(3, tokens = 10, order = 50),
            )

        val selection = WorldBookBudget.select(matches, budgetTokens = 25)

        // 注入顺序按 order 升序：uid1(100) 在 uid2(200) 前面。
        assertEquals(listOf(1, 2), selection.included.map { it.entry.uid })
        assertEquals(listOf(3), selection.dropped.map { it.match.entry.uid })
        assertEquals(DropReason.OVER_BUDGET, selection.dropped[0].reason)
        assertEquals(20, selection.usedTokens)
    }

    @Test
    fun stopsAtFirstOverflow() {
        val matches =
            listOf(
                candidate(1, tokens = 10, order = 300),
                candidate(2, tokens = 100, order = 200),
                candidate(3, tokens = 1, order = 100),
            )

        val selection = WorldBookBudget.select(matches, budgetTokens = 50)

        assertEquals(listOf(1), selection.included.map { it.entry.uid })
        assertEquals(listOf(2, 3), selection.dropped.map { it.match.entry.uid })
        assertEquals(DropReason.OVER_BUDGET, selection.dropped[0].reason)
        // uid3 自己装得下，但"溢出即停"：排在装不下的条目后面就一起停。
        assertEquals(DropReason.STOPPED_AFTER_OVERFLOW, selection.dropped[1].reason)
    }

    @Test
    fun ignoreBudgetEntriesAlwaysFitAndCostNothing() {
        val matches =
            listOf(
                candidate(1, tokens = 100, order = 300, ignoreBudget = true),
                candidate(2, tokens = 10, order = 500),
                candidate(3, tokens = 1, order = 100, ignoreBudget = true),
            )

        val selection = WorldBookBudget.select(matches, budgetTokens = 5)

        // uid2 先把预算撑爆，排在它后面的 uid3 仍豁免进得去；豁免条目不占预算。
        assertEquals(listOf(3, 1), selection.included.map { it.entry.uid })
        assertEquals(listOf(2), selection.dropped.map { it.match.entry.uid })
        assertEquals(0, selection.usedTokens)
    }

    @Test
    fun includedOrderIsAscendingInsertionOrder() {
        val matches =
            listOf(
                candidate(1, tokens = 1, order = 30),
                candidate(2, tokens = 1, order = 10),
                candidate(3, tokens = 1, order = 20),
                candidate(4, tokens = 1, order = 10),
            )

        val selection = WorldBookBudget.select(matches, budgetTokens = 100)

        assertEquals(listOf(2, 4, 3, 1), selection.included.map { it.entry.uid })
    }

    @Test
    fun budgetIsQuarterOfContextByDefault() {
        assertEquals(2048, WorldBookBudget.budgetTokens(contextTokens = 8192, book = WorldBook()))
    }

    @Test
    fun bookTokenBudgetAndCapLimitTheBudget() {
        val tight = WorldBook(tokenBudget = 512)
        val loose = WorldBook(tokenBudget = 4096)

        assertEquals(512, WorldBookBudget.budgetTokens(8192, tight))
        assertEquals(2048, WorldBookBudget.budgetTokens(8192, loose))
        assertEquals(100, WorldBookBudget.budgetTokens(8192, WorldBook(), cap = 100))
        assertEquals(2048, WorldBookBudget.budgetTokens(8192, WorldBook(), cap = 0))
    }

    @Test
    fun zeroPercentDisablesTheBudget() {
        val matches = listOf(candidate(1, tokens = 100_000, order = 10))

        val budget = WorldBookBudget.budgetTokens(8192, WorldBook(), percent = 0)
        val selection = WorldBookBudget.select(matches, budget)

        assertEquals(WorldBookBudget.UNLIMITED, budget)
        assertEquals(listOf(1), selection.included.map { it.entry.uid })
    }

    private fun candidate(
        uid: Int,
        tokens: Int,
        order: Int = 0,
        constant: Boolean = false,
        ignoreBudget: Boolean? = null,
    ): WorldBookMatch {
        val entry =
            WorldBookEntry(
                uid = uid,
                constant = constant,
                insertionOrder = order,
                ignoreBudget = ignoreBudget,
            )
        return WorldBookMatch(entry = entry, matchedKeys = emptyList(), constant = constant, tokens = tokens)
    }
}
