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
        val budget = chatBudget(200.dp, hudVisible = true, panelVisible = true, bannerVisible = false)
        assertEquals(120.dp, 200.dp - budget.hud - budget.panel)
    }

    @Test
    fun aLargeRoomStillLeavesRoomForMessages() {
        val budget = chatBudget(1000.dp, hudVisible = true, panelVisible = true, bannerVisible = false)
        assertTrue(1000.dp - budget.hud - budget.panel >= MIN_MESSAGE)
    }

    @Test
    fun aRoomSmallerThanTheMinimumHandsEverythingToMessages() {
        val budget = chatBudget(40.dp, hudVisible = true, panelVisible = true, bannerVisible = false)
        assertEquals(0.dp, budget.hud)
        assertEquals(0.dp, budget.panel)
    }

    @Test
    fun theBudgetNeverGoesNegative() {
        val budget = chatBudget(0.dp, hudVisible = true, panelVisible = true, bannerVisible = false)
        assertTrue(budget.hud >= 0.dp)
        assertTrue(budget.panel >= 0.dp)
    }

    /** 玩法关着的时候玩法条不占高度：面板不能替它挨饿。 */
    @Test
    fun thePanelGetsTheRoomWhenTheHudIsHidden() {
        val budget = chatBudget(180.dp, hudVisible = false, panelVisible = true, bannerVisible = false)
        assertEquals(0.dp, budget.hud)
        assertEquals(60.dp, budget.panel)
    }

    /** 面板没打开就不给它留位置。 */
    @Test
    fun aClosedPanelGetsNoRoom() {
        val budget = chatBudget(200.dp, hudVisible = true, panelVisible = false, bannerVisible = false)
        assertEquals(0.dp, budget.panel)
    }

    /** 两个都开着就各分一半：谁也不该把对方挤成零高度。 */
    @Test
    fun bothVisibleSplitTheRoom() {
        val budget = chatBudget(200.dp, hudVisible = true, panelVisible = true, bannerVisible = false)
        assertTrue(budget.hud > 0.dp)
        assertTrue(budget.panel > 0.dp)
    }

    /** 键盘把房间压矮时，面板要比平时更高，下一行才不会被切在输入栏上。消息区仍保住下限。 */
    @Test
    fun keyboardGivesTheOpenPanelATallerShare() {
        val closed = chatBudget(320.dp, hudVisible = false, panelVisible = true, bannerVisible = false)
        val open =
            chatBudget(
                320.dp,
                hudVisible = false,
                panelVisible = true,
                bannerVisible = false,
                keyboardOpen = true,
            )

        assertTrue(open.panel > closed.panel)
        assertTrue(320.dp - open.panel >= MIN_MESSAGE)
        assertEquals(0.dp, open.hud)
    }

    /** 错误横幅也从预算里扣：它一样占高度。 */
    @Test
    fun theErrorBannerTakesItsRoomFromTheBudget() {
        val withBanner = chatBudget(200.dp, hudVisible = false, panelVisible = true, bannerVisible = true)
        val without = chatBudget(200.dp, hudVisible = false, panelVisible = true, bannerVisible = false)
        assertTrue(withBanner.panel < without.panel)
    }
}
