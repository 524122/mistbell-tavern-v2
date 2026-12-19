package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 顶栏菜单：面板开着时写成「收起」。 */
class ChatBarCopyTest {
    @Test
    fun journalNamesThePanelUntilItIsOpen() {
        assertEquals("故事记录", ChatBarCopy.journal(open = false))
        assertEquals("收起故事记录", ChatBarCopy.journal(open = true))
    }

    @Test
    fun behindNamesThePanelUntilItIsOpen() {
        assertEquals("幕后详情", ChatBarCopy.behind(open = false))
        assertEquals("收起幕后详情", ChatBarCopy.behind(open = true))
        assertEquals("更多", ChatBarCopy.MORE)
    }
}
