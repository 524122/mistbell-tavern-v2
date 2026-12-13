package com.mistbell.tavern.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 发送按钮和设备测试用同一个就绪状态。没准备好时按钮不可用。 */
class ChatReadyTest {
    @Test
    fun sendStaysDisabledUntilReady() {
        assertFalse(ChatUiState().sendEnabled())
        assertTrue(ChatUiState(ready = true).sendEnabled())
    }
}
