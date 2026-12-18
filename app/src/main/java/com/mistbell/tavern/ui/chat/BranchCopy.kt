package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.local.entity.MessageRole

/**
 * 分支面板上的短句。
 *
 * 玩家不该看到数据库的说法：这里只讲「还有别的路」「切过去」「重新生成」。
 */
object BranchCopy {
    const val TITLE = "分支"
    const val HIDE = "收起分支"
    const val SWITCH = "切过去"
    const val CURRENT = "当前"
    const val RECHOOSE = "从这里重选"
    const val REGENERATE = "重新生成"
    const val REGENERATE_LAST = "重新生成最后一条回复"
    const val EMPTY = "还没有别的选择。说过的每句话都只有一条路。"
    const val OTHER_ROAD = "这里还有别的路："
    const val SWITCHED = "已经换到另一条路。原来那条还在，随时能切回去。"
    const val RECHOSEN = "回到那次选择之前了。说一句别的，就是另一条路。"

    fun entry(count: Int): String = if (count > 0) "$TITLE · $count" else TITLE

    fun option(
        role: String,
        preview: String,
    ): String = (if (role == MessageRole.USER.storageValue) "我：" else "角色：") + preview
}
