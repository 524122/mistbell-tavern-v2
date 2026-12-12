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
 * 用户往上翻才停止跟随。
 *
 * 只有用户自己拖动或甩动才算：程序补滚走的是 SideEffect。
 * 把程序滚动当成用户上翻，消息区就再也贴不回底部。
 */
internal fun userScrolledUp(
    userInput: Boolean,
    deltaY: Float,
): Boolean = userInput && deltaY > 0f
