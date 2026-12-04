package com.mistbell.tavern.data.local.entity

/**
 * 消息角色。
 *
 * 存进 Room 时用 [storageValue] 落库，读出来用 [fromStorage] 还原；
 * 未知值一律按 user 处理，不让一条脏数据把整个会话读崩。
 */
enum class MessageRole(val storageValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system"),
    ;

    companion object {
        fun fromStorage(value: String): MessageRole = entries.firstOrNull { it.storageValue == value } ?: USER
    }
}
