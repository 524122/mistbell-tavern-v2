package com.mistbell.tavern.ui.character

/**
 * 删除确认上的短句。
 *
 * 删角色会级联去掉对话、记得的事、世界书和玩法记录，立绘文件也跟着删。
 * 应用不做备份，点一下菜单就删掉，这些内容找不回来。
 * 文案放在这里，单测不用起 Compose 也能核对确认框说了什么。
 */
object CharacterDeleteCopy {
    const val CONFIRM = "删除"
    const val DISMISS = "取消"
    const val BODY = "对话、记得的事、世界书和立绘会一起去掉，不能恢复。"

    fun title(name: String): String {
        val shown = name.trim().ifBlank { UNNAMED }
        return "删除「$shown」？"
    }

    private const val UNNAMED = "这位角色"
}
