package com.mistbell.tavern.ui.chat

/**
 * 哪块面板开着。两块不会同时为真：都开着会把消息区挤没。
 */
internal data class OpenPanels(
    val memory: Boolean,
    val trace: Boolean,
)

/**
 * 聊天顶栏上的短句。
 *
 * 记得和注入溯源收进「更多」，避免和角色名抢同一行的宽度。
 * 玩法开关只有 [storySurface] 允许时才出现。面板开着时，菜单项写成「收起」。
 */
object ChatBarCopy {
    const val MORE = "更多"
    const val OPEN_PLAY = "开启玩法"
    const val CLOSE_PLAY = "关闭玩法"
    const val TRACE = "注入溯源"
    const val HIDE_TRACE = "收起注入溯源"

    fun memory(
        count: Int,
        open: Boolean,
    ): String = if (open) "收起记得" else "记得 $count"

    fun trace(open: Boolean): String = if (open) HIDE_TRACE else TRACE
}
