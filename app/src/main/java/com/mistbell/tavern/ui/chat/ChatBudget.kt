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

/** 错误横幅最多占的高度。字体放大也不会超过这个数。 */
internal val BANNER_MAX = 48.dp

/** 玩法条最多占可挤压区的比例。 */
private const val HUD_SHARE = 0.4f

/** 面板最多占可挤压区的比例。 */
private const val PANEL_SHARE = 0.35f

/**
 * 把可挤压的高度分给玩法条和面板。
 *
 * room 是消息区、玩法条和面板合起来能用的高度。
 * hudVisible / panelVisible 说明各自是不是真的画出来了：
 * 玩法关着的时候它不占高度，面板就不该替它挨饿；
 * 面板没打开的时候也不该先给它留一份。
 * 两者都开着就各分一半：都是玩家主动打开的，谁也不该把对方挤成零高度。
 * bannerVisible 是错误横幅，同样要从预算里扣掉。
 * room 连 [MIN_MESSAGE] 都装不下时，两边都分不到高度，消息区保住。
 */
internal fun chatBudget(
    room: Dp,
    hudVisible: Boolean,
    panelVisible: Boolean,
    bannerVisible: Boolean,
): ChatBudget {
    val chrome = maxOf(0.dp, room - MIN_MESSAGE - bannerHeight(bannerVisible))
    val both = hudVisible && panelVisible
    val share = if (both) chrome / 2 else chrome
    val hud = if (hudVisible) minOf(room * HUD_SHARE, share) else 0.dp
    val panel = if (panelVisible) minOf(room * PANEL_SHARE, share) else 0.dp
    return ChatBudget(hud = hud, panel = panel)
}

/** 错误横幅最多两行，预算里按 [BANNER_MAX] 留高度。 */
private fun bannerHeight(visible: Boolean): Dp = if (visible) BANNER_MAX else 0.dp
