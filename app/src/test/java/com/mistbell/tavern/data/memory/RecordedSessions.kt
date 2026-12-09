package com.mistbell.tavern.data.memory

import com.mistbell.tavern.data.local.entity.MessageRole

/**
 * 12 段短对话，给真实抽取用。
 *
 * 旧仓库的 12×300 楼语料不在这个仓库里。这里每段正好 3 条用户消息，
 * 和线上「满 3 条才抽取」同一批，取值词写在对话里，方便回放后对关键词。
 */
data class SessionScript(
    val id: String,
    val dialogue: String,
    val expects: List<String>,
)

object RecordedSessions {
    const val COUNT = 12

    fun all(): List<SessionScript> = (0 until COUNT).map { session(it) }

    fun select(spec: String?): List<SessionScript> {
        if (spec.isNullOrBlank()) return all()
        val wanted = spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val chosen = all().filter { it.id in wanted }
        check(chosen.size == wanted.size) { "不认识的会话：" + spec }
        return chosen
    }

    private fun session(index: Int): SessionScript {
        val shop = "书店$index"
        val cat = "白猫$index"
        val clerk = "店员$index"
        val actor = "角色$index"
        val user = MessageRole.USER.storageValue
        val assistant = MessageRole.ASSISTANT.storageValue
        val lines =
            listOf(
                user + ": " + clerk + "在" + shop + "工作",
                assistant + ": 记下了",
                user + ": " + actor + "喜欢春雨，也有" + cat,
                assistant + ": 好",
                user + ": " + actor + "不再喜欢春雨，已改为冬雪。路灯还亮着",
            )
        val number = (index + 1).toString().padStart(PAD, '0')
        return SessionScript("s$number", lines.joinToString("\n"), listOf(shop, "冬雪", cat))
    }

    private const val PAD = 2
}
