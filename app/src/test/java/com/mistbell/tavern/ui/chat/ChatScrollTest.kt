package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴底的两个算式。
 *
 * 视口末尾留着的 afterContentPadding 也要算进溢出量：
 * 少算这一段，最后一条永远差一截，贴不到底。
 * 只有用户自己往上翻才停止跟随：程序补滚走的是 SideEffect，
 * 把程序滚动当成用户上翻，消息区就再也贴不回底部。
 */
class ChatScrollTest {
    @Test
    fun theTailPaddingCountsTowardsTheOverflow() {
        assertEquals(48, tailOverflow(tailEnd = 1000, afterContentPadding = 48, viewportEndOffset = 1000))
    }

    @Test
    fun aTailInsideTheViewportNeedsNoScroll() {
        assertEquals(-20, tailOverflow(tailEnd = 980, afterContentPadding = 0, viewportEndOffset = 1000))
    }

    @Test
    fun onlyUserInputCountsAsScrollingUp() {
        assertTrue(userScrolledUp(userInput = true, deltaY = 12f))
    }

    @Test
    fun aProgrammaticScrollDoesNotStopFollowing() {
        assertFalse(userScrolledUp(userInput = false, deltaY = 12f))
    }

    @Test
    fun scrollingDownIsNotScrollingUp() {
        assertFalse(userScrolledUp(userInput = true, deltaY = -12f))
    }
}
