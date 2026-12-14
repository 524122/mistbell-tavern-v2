package com.mistbell.tavern.ui.character

/**
 * 列表上玩家能看见的计数，以及欢迎卡要不要展开。
 *
 * 搜索之后右上角跟着当前结果走。没有命中时仍写全部人数，看起来像没筛过。
 * 已经有角色时，大欢迎卡会把第二张卡的按钮顶到屏幕底。
 */
object CharacterListFeedback {
    fun countLabel(shown: Int): String = "$shown 位"

    fun showFullWelcome(characterCount: Int): Boolean = characterCount == 0
}
