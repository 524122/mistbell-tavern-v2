package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.LegacyPortraitKeep

/**
 * 把库里的东西读成一份备份。
 *
 * 读到的每一样都按原样带走：记忆的锁定状态、判定的待叙述标记、
 * 会话当前走到哪一句。世界书整本带走，不拆条目——条目的字段随酒馆版本增长，
 * 拆开就会丢未知字段。
 */
internal class BackupExporter(
    private val store: BackupStore,
    private val avatars: AvatarStore,
) {
    suspend fun export(appVersion: String): BackupExport {
        val payload = store.snapshot()
        val portraits = portraits(payload.characters)
        val bytes =
            BackupArchive.write(
                payload = payload,
                portraits = portraits.portraits,
                exportedAt = System.currentTimeMillis(),
                appVersion = appVersion,
            )
        return BackupExport(
            bytes = bytes,
            characters = payload.characters.size,
            conversations = payload.conversations.size,
            messages = payload.messages.size,
            missingPortraits = portraits.missing,
        )
    }

    /**
     * 立绘一张张读出来。
     *
     * 读不到的不塞占位图：占位图会让「备份里有图」这句话变成假的。
     * 缺的张数报给界面，让用户知道哪张卡少了图。
     */
    private fun portraits(characters: List<BackupCharacter>): PortraitBundle {
        val portraits = mutableMapOf<String, ByteArray>()
        var missing = 0
        for (character in characters) {
            val bytes = portraitBytes(character)
            if (bytes == null) {
                if (character.portraitKey != null) missing += 1
            } else {
                portraits[archiveKey(character)] = bytes
            }
        }
        return PortraitBundle(portraits, missing)
    }

    private fun portraitBytes(character: BackupCharacter): ByteArray? =
        when {
            character.portraitKey != null -> avatars.read(character.portraitKey)
            // 旧版本留下的 {id}.png：只认这次启动确认留下的那一张。
            // 不然会读到后来复用同一个 id、自己没有图的角色。
            LegacyPortraitKeep.contains(character.id) -> avatars.read(character.id.toString())
            else -> null
        }

    /** 备份里的立绘名字。旧图没有标识，就用角色 id 当名字。 */
    private fun archiveKey(character: BackupCharacter): String = character.portraitKey ?: character.id.toString()

    /** 立绘与其缺失张数。 */
    private class PortraitBundle(
        val portraits: Map<String, ByteArray>,
        val missing: Int,
    )
}
