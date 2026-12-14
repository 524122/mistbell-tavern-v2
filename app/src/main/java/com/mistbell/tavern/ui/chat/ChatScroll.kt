package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState

/**
 * 把列表滚到最新一条的结尾。
 *
 * 末条可能比视口还高：scrollToItem 只把它的顶对齐，溢出的部分要再推进视口。
 */
suspend fun LazyListState.scrollToBottom() {
    val last = layoutInfo.totalItemsCount - 1
    if (last < 0) return
    scrollToItem(last)
    val tail = layoutInfo.visibleItemsInfo.lastOrNull() ?: return
    val overflow = tailOverflow(tail.offset + tail.size, layoutInfo.afterContentPadding, layoutInfo.viewportEndOffset)
    if (overflow > 0) scrollBy(overflow.toFloat())
}

/**
 * 末条末尾离视口末尾还差多少像素。
 *
 * 视口末尾留着一段 afterContentPadding：那块不画内容，却占着滚动范围。
 * 少算这一段，最后一条永远差一截，贴不到底。
 */
internal fun tailOverflow(
    tailEnd: Int,
    afterContentPadding: Int,
    viewportEndOffset: Int,
): Int = tailEnd + afterContentPadding - viewportEndOffset

/**
 * 用户往回翻才停止跟随。
 *
 * 只有用户自己拖动或甩动才算：程序补滚走的是 SideEffect。
 * 符号约定跟着 Compose 的手势走：LazyColumn 的 reverseDirection 是 true，
 * 回调里拿到的是手指的移动方向——正数是手指下移，也就是露出更早的消息。
 * 还要真的滚动了才作数：拖不动的时候不取消跟随，
 * 不然一条短消息就能把跟随标记关掉，后面新消息不再贴底。
 */
internal fun userScrolledUp(
    userInput: Boolean,
    deltaY: Float,
): Boolean = userInput && deltaY > 0f

/**
 * 列表到底了没有。只有历史加载出来才算数。
 *
 * 加载期间空态占位会占满视口，canScrollForward 一直是 false，
 * 那会把「用户正在看旧消息」的跟随标记抹掉。
 */
internal fun atBottom(
    loaded: Boolean,
    canScrollForward: Boolean,
): Boolean = loaded && !canScrollForward
