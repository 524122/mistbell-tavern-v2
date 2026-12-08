package com.mistbell.tavern.data.avatar

import java.io.File

/**
 * 角色立绘（原卡 PNG）的存放处。
 *
 * 为什么放文件而不是进 Room：一张卡的立绘动辄几百 KB，塞进 characters 表会让列表查询
 * 每次都把它们全读出来；而且卡本体已经以 JSON 存库（见 CharacterEntity），
 * 再加一个 BLOB 列又要改表结构、补迁移、补迁移测试。
 *
 * 文件名用角色 id：重新导入同一张卡会得到新 id，旧图跟着旧角色走，删除角色时一并删掉。
 */
class AvatarStore(private val root: File) {
    /** 写入立绘；目录不存在就建。 */
    fun write(
        characterId: Long,
        png: ByteArray,
    ) {
        root.mkdirs()
        fileOf(characterId).writeBytes(png)
    }

    /** 读立绘；没有就返回 null（JSON 卡与手工新建的角色没有图）。 */
    fun read(characterId: Long): ByteArray? {
        val file = fileOf(characterId)
        return if (file.isFile) file.readBytes() else null
    }

    /** 删除角色时调用；文件本来就不在也不报错。 */
    fun delete(characterId: Long) {
        fileOf(characterId).delete()
    }

    private fun fileOf(characterId: Long): File = File(root, characterId.toString() + PNG_SUFFIX)

    private companion object {
        const val PNG_SUFFIX = ".png"
    }
}
