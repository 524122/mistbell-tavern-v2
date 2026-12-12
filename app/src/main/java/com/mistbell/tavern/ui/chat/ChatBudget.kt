package com.mistbell.tavern.ui.chat

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 高度预算：玩法条和面板能占多少，剩下的留给消息。
 *
 * 键盘弹起、玩法条展开、面板打开同时发生时，可挤压的高度会变得很小。
 * 消息区至少留 [MIN_MESSAGE]：玩法条和面板再挤，也不能把消息挤没。
 */
internal data class ChatBudget(
    val hud: Dp,
    val panel: Dp,
)

/** 消息区最少要留的高度。 */
internal val MIN_MESSAGE = 120.dp

/** 玩法条最多占可挤压区的比例。 */
private const val HUD_SHARE = 0.4f

/** 面板最多占可挤压区的比例。 */
private const val PANEL_SHARE = 0.35f

/**
 * 把可挤压的高度分给玩法条和面板。
 *
 * room 是消息区、玩法条和面板合起来能用的高度。
 * 玩法条先分，面板拿剩下的：两个都开着也吃不掉消息区。
 * room 连 [MIN_MESSAGE] 都装不下时，两边都分不到高度，消息区保住。
 */
internal fun chatBudget(room: Dp): ChatBudget {
    val chrome = maxOf(0.dp, room - MIN_MESSAGE)
    val hud = minOf(room * HUD_SHARE, chrome)
    val panel = minOf(room * PANEL_SHARE, chrome - hud)
    return ChatBudget(hud = hud, panel = panel)
}
