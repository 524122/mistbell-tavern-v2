package com.mistbell.tavern.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * 系统返回和高度预算对键盘的看法不一样。
 *
 * 浮动键盘不占底部高度，但输入框有焦点时它仍在。返回按「还在不在」拦截。
 * 预算只看底部被顶起来多少：高度是 0 就不该把消息区再挤矮。
 * 第一次返回先收起键盘，第二次才离开聊天。
 */
object ChatBack {
    fun hidesKeyboard(keyboardVisible: Boolean): Boolean = keyboardVisible

    fun occupiesBottom(bottomPx: Int): Boolean = bottomPx > 0

    /** 清掉焦点，再让输入法自己藏起来。 */
    fun dismiss(
        clearFocus: () -> Unit,
        hideKeyboard: () -> Unit,
    ) {
        clearFocus()
        hideKeyboard()
    }

    /**
     * 打开面板前要清掉焦点并收起键盘。
     * 浮动键盘不占底部高度，留着焦点它会悬在面板上，触摸被输入法截走，
     * 面板既滚不动也点不到锁定。
     */
    internal fun hidesKeyboardForPanels(panels: OpenPanels): Boolean = panels.any

    /** 面板开着就收起键盘。收面板时不动键盘，免得把正在输入的焦点也带走。 */
    internal fun dismissForPanels(
        panels: OpenPanels,
        clearFocus: () -> Unit,
        hideKeyboard: () -> Unit,
    ) {
        if (hidesKeyboardForPanels(panels)) {
            dismiss(clearFocus, hideKeyboard)
        }
    }
}

/** 键盘把底部顶起来多少。浮动键盘这里是 0，只给高度预算用。 */
@Composable
internal fun keyboardOpen(): Boolean = ChatBack.occupiesBottom(WindowInsets.ime.getBottom(LocalDensity.current))

/**
 * 输入框有焦点，或键盘占着底部，都算键盘还在。
 * 浮动键盘不报底部高度，只能靠焦点判断。
 */
@Composable
internal fun HideKeyboardOnBack(inputFocused: Boolean) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val visible = inputFocused || keyboardOpen()
    BackHandler(enabled = ChatBack.hidesKeyboard(visible)) {
        ChatBack.dismiss(focusManager::clearFocus) { keyboard?.hide() }
    }
}
