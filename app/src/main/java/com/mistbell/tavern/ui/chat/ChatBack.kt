package com.mistbell.tavern.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * 系统返回要不要先收起键盘。
 *
 * 键盘还占着下半屏时，按一次返回不该直接离开聊天。先收起键盘，再按一次才回去。
 */
object ChatBack {
    fun hidesKeyboard(imeVisible: Boolean): Boolean = imeVisible
}

/** 这一刻键盘是不是盖着屏幕。预算和返回都用同一个判断。 */
@Composable
internal fun keyboardOpen(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

/** 键盘开着时吃掉这一次系统返回，清掉焦点并把键盘收起来。 */
@Composable
internal fun HideKeyboardOnBack() {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(enabled = ChatBack.hidesKeyboard(imeVisible)) {
        focusManager.clearFocus()
        keyboard?.hide()
    }
}
