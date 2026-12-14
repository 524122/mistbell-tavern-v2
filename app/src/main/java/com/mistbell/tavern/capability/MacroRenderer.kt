package com.mistbell.tavern.capability

import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.MacroEngine

/**
 * 宏渲染。
 *
 * 它不是一段提示词：卡字段、世界书和本轮输入在贡献之前先过这里。
 * 历史消息不走这里，库里存的已经是当时渲染过的文本。
 */
object MacroRenderer {
    fun render(
        text: String,
        macros: MacroContext,
    ): String = MacroEngine.render(text, macros).text
}
