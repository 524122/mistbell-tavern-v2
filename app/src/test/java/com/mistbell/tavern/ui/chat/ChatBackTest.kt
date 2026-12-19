package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 返回看键盘还在不在，预算只看它占了多少高度。第一次返回先收起键盘。 */
class ChatBackTest {
    @Test
    fun backHidesTheKeyboardWhileItIsOpen() {
        assertTrue(ChatBack.hidesKeyboard(keyboardVisible = true))
        assertFalse(ChatBack.hidesKeyboard(keyboardVisible = false))
    }

    @Test
    fun floatingKeyboardTakesNoLayoutHeight() {
        assertFalse(ChatBack.occupiesBottom(0))
        assertTrue(ChatBack.occupiesBottom(1))
    }

    @Test
    fun openingAPanelDismissesTheKeyboard() {
        assertTrue(ChatBack.hidesKeyboardForPanels(OpenPanels(journal = true, behind = false)))
        assertTrue(ChatBack.hidesKeyboardForPanels(OpenPanels(journal = false, behind = true)))
        assertTrue(ChatBack.hidesKeyboardForPanels(OpenPanels(journal = false, behind = false, branch = true)))
        assertFalse(ChatBack.hidesKeyboardForPanels(OpenPanels(journal = false, behind = false)))
    }

    @Test
    fun firstBackClearsFocusThenHidesTheKeyboard() {
        var cleared = false
        var hidden = false
        ChatBack.dismiss({ cleared = true }, { hidden = true })
        assertTrue(cleared)
        assertTrue(hidden)
    }
}
