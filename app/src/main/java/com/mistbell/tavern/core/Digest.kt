package com.mistbell.tavern.core

import java.security.MessageDigest

/** 账本摘要。回放先比这个；提示词变了，摘要必须变。 */
object Digest {
    fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { byte -> "%02x".format(byte) }
    }
}
