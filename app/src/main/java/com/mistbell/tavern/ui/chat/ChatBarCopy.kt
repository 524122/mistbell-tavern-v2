package com.mistbell.tavern.ui.chat

/**
 * 哪块面板开着。三块不会同时为真：都开着会把消息区挤没。
 */
internal data class OpenPanels(
    val journal: Boolean,
    val behind: Boolean,
    val branch: Boolean = false,
) {
    /** 有面板开着。 */
    val any: Boolean get() = journal || behind || branch
}

/**
 * 聊天顶栏上的短句。
 *
 * 故事记录与幕后详情收进「更多」，避免和角色名抢同一行的宽度。
 * 玩法开关只有 [storySurface] 允许时才出现。面板开着时，菜单项写成「收起」。
 */
object ChatBarCopy {
    const val MORE = "更多"
    const val OPEN_PLAY = "开启玩法"
    const val CLOSE_PLAY = "关闭玩法"
    const val JOURNAL = "故事记录"
    const val HIDE_JOURNAL = "收起故事记录"
    const val BEHIND = "幕后详情"
    const val HIDE_BEHIND = "收起幕后详情"

    fun journal(open: Boolean): String = if (open) HIDE_JOURNAL else JOURNAL

    fun behind(open: Boolean): String = if (open) HIDE_BEHIND else BEHIND
}
