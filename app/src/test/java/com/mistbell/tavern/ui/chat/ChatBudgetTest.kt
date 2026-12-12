package com.mistbell.tavern.ui.chat

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 高度预算：玩法条和面板再挤，也不能把消息区挤没。
 */
class ChatBudgetTest {
    @Test
    fun theMessageAreaKeepsItsMinimum() {
        val budget = chatBudget(300.dp)
        assertEquals(120.dp, 300.dp - budget.hud - budget.panel)
    }

    @Test
    fun aLargeRoomStillLeavesRoomForMessages() {
        val budget = chatBudget(1000.dp)
        assertTrue(1000.dp - budget.hud - budget.panel >= MIN_MESSAGE)
    }

    @Test
    fun aRoomSmallerThanTheMinimumHandsEverythingToMessages() {
        val budget = chatBudget(40.dp)
        assertEquals(0.dp, budget.hud)
        assertEquals(0.dp, budget.panel)
    }

    @Test
    fun theBudgetNeverGoesNegative() {
        val budget = chatBudget(0.dp)
        assertTrue(budget.hud >= 0.dp)
        assertTrue(budget.panel >= 0.dp)
    }
}
