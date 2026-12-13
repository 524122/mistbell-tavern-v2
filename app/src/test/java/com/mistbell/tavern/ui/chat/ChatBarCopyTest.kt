package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** 顶栏菜单要写出当前条数，面板开着时改成收起。 */
class ChatBarCopyTest {
    @Test
    fun memoryNamesTheCountUntilThePanelIsOpen() {
        assertEquals("记得 4", ChatBarCopy.memory(count = 4, open = false))
        assertEquals("记得 0", ChatBarCopy.memory(count = 0, open = false))
        assertEquals("收起记得", ChatBarCopy.memory(count = 4, open = true))
    }

    @Test
    fun traceNamesThePanelUntilItIsOpen() {
        assertEquals("注入溯源", ChatBarCopy.trace(open = false))
        assertEquals("收起注入溯源", ChatBarCopy.trace(open = true))
        assertEquals("更多", ChatBarCopy.MORE)
    }
}
