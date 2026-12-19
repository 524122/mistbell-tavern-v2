package com.mistbell.tavern.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 三块面板的开合。
 *
 * 一次只开一块：都开着会把消息区挤没，输入栏就没有位置了。
 */
internal class ChatPanelsState {
    var journal by mutableStateOf(false)
    var behind by mutableStateOf(false)
    var branch by mutableStateOf(false)

    /** 顶栏点了哪一项：开着的关上，没开的打开。 */
    fun pick(next: OpenPanels) {
        journal = next.journal
        behind = next.behind
        if (journal || behind) branch = false
    }

    /** 分支面板的开关。开着它时把另两块收起来。 */
    fun toggleBranch() {
        branch = !branch
        if (branch) {
            journal = false
            behind = false
        }
    }

    fun any(): Boolean = journal || behind || branch

    fun open(): OpenPanels = OpenPanels(journal, behind, branch)

    /**
     * 输入框拿到焦点时把面板全收起来。
     * 重新弹出的浮动键盘会盖住面板，面板既滚不动也点不到锁定。
     */
    fun closeAll() {
        journal = false
        behind = false
        branch = false
    }
}
