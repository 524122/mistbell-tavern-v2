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
 * 只有用户自己往回翻才停止跟随：程序补滚走的是 SideEffect，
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

    /** 回调里拿到的是手指的移动方向：正数是手指下移，露出了更早的消息。 */
    @Test
    fun onlyUserInputCountsAsScrollingUp() {
        assertTrue(userScrolledUp(userInput = true, deltaY = 12f))
    }

    @Test
    fun aProgrammaticScrollDoesNotStopFollowing() {
        assertFalse(userScrolledUp(userInput = false, deltaY = 12f))
    }

    @Test
    fun scrollingTowardsNewerMessagesIsNotScrollingUp() {
        assertFalse(userScrolledUp(userInput = true, deltaY = -12f))
    }

    /** 拖不动的时候不取消跟随：一条短消息就能把标记关掉的话，后面新消息不再贴底。 */
    @Test
    fun aDragThatMovedNothingDoesNotStopFollowing() {
        assertFalse(userScrolledUp(userInput = true, deltaY = 0f))
    }

    /** 加载期间的空态占位不算到底：会把「用户正在看旧消息」的标记抹掉。 */
    @Test
    fun theEmptyStateIsNotTheBottom() {
        assertFalse(atBottom(loaded = false, canScrollForward = false))
    }

    @Test
    fun aLoadedListAtTheEndIsTheBottom() {
        assertTrue(atBottom(loaded = true, canScrollForward = false))
    }

    @Test
    fun aLoadedListWithMoreBelowIsNotTheBottom() {
        assertFalse(atBottom(loaded = true, canScrollForward = true))
    }
}
