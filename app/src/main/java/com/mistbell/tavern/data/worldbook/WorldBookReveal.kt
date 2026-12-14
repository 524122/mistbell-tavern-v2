package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.data.interop.EntryVisibility
import com.mistbell.tavern.data.interop.RevealBy
import com.mistbell.tavern.data.interop.WorldBookEntry

/**
 * 一条隐藏条目在这段活跃路径上有没有被说破。
 *
 * 揭示不落库。弃掉的分支不在这份消息里，就不会把谜底交还给当前这条路径。
 * 扫的是整段路径，不受条目扫描深度限制：深度只管这一轮触发，不管角色知不知道。
 */
object WorldBookReveal {
    const val LABEL = "角色尚不知道"

    fun revealed(
        entry: WorldBookEntry,
        messages: List<ScanMessage>,
    ): Boolean {
        if (entry.visibility != EntryVisibility.HIDDEN) return true
        val text = textOf(messages.filter { heard(entry.revealBy, it.role) })
        return entry.revealKeys.any { key ->
            WorldBookKeys.matches(key, text, entry.caseSensitive == true, entry.matchWholeWords == true)
        }
    }

    private fun heard(
        audience: RevealBy,
        role: String,
    ): Boolean {
        return when (audience) {
            RevealBy.ANY -> true
            RevealBy.PLAYER -> role == USER
            RevealBy.CHARACTER -> role == ASSISTANT
        }
    }

    /** 名字前缀与触发扫描的默认口径相同。揭示词若等于角色名，会在角色开口后命中，这是已知风险。 */
    private fun textOf(messages: List<ScanMessage>): String {
        return messages.joinToString("\n") { message ->
            if (message.name.isBlank()) message.text else message.name + ": " + message.text
        }
    }

    private const val USER = "user"
    private const val ASSISTANT = "assistant"
}
