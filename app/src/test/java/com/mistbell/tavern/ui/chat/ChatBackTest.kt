package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 键盘开着时系统返回先收起键盘。键盘不在时，同一次返回才离开聊天。 */
class ChatBackTest {
    @Test
    fun backHidesTheKeyboardWhileItIsOpen() {
        assertTrue(ChatBack.hidesKeyboard(imeVisible = true))
        assertFalse(ChatBack.hidesKeyboard(imeVisible = false))
    }
}
