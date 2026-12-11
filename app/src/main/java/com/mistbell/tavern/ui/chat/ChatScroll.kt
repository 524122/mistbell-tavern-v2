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
    val overflow = tail.offset + tail.size - layoutInfo.viewportEndOffset
    if (overflow > 0) scrollBy(overflow.toFloat())
}
