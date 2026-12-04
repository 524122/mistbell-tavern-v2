package com.mistbell.tavern.data.prompt

/**
 * 装配好的一条提示词消息。
 *
 * role 直接用兼容端点的字段名（system / user / assistant），
 * 不在本地另造一套枚举再翻译。
 */
data class PromptMessage(
    val role: String,
    val content: String,
)

/**
 * 角色名的常量。
 */
object PromptRoles {
    const val SYSTEM = "system"
    const val USER = "user"
    const val ASSISTANT = "assistant"
}
