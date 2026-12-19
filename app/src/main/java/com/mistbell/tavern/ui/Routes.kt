package com.mistbell.tavern.ui

/**
 * 路由表。
 */
object Routes {
    const val CHARACTERS = "characters"
    const val SETTINGS = "settings"
    const val BACKUP = "backup"
    const val EDITOR = "editor"
    const val CHAT = "chat"
    const val ARG_ID = "id"

    fun editor(id: Long) = EDITOR + "/" + id

    fun chat(id: Long) = CHAT + "/" + id
}
