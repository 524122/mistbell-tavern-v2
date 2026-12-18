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
    var memory by mutableStateOf(false)
    var trace by mutableStateOf(false)
    var branch by mutableStateOf(false)

    /** 顶栏点了哪一项：开着的关上，没开的打开。 */
    fun pick(next: OpenPanels) {
        memory = next.memory
        trace = next.trace
        if (memory || trace) branch = false
    }

    /** 分支面板的开关。开着它时把另两块收起来。 */
    fun toggleBranch() {
        branch = !branch
        if (branch) {
            memory = false
            trace = false
        }
    }

    fun any(): Boolean = memory || trace || branch

    fun open(): OpenPanels = OpenPanels(memory, trace)
}
