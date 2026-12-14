package com.mistbell.tavern.data.avatar

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 角色立绘（原卡 PNG）的存放处。
 *
 * 为什么放文件而不是进 Room：一张卡的立绘动辄几百 KB，塞进 characters 表会让列表查询
 * 每次都把它们全读出来；而且卡本体已经以 JSON 存库（见 CharacterEntity），
 * 再加一个 BLOB 列又要改表结构、补迁移、补迁移测试。
 *
 * 已经导入成功的文件名是角色行上的立绘标识，不是角色 id。
 * 提交失败时 SQLite 会把同一个 id 发给下一行；文件若叫 `{id}.png`，下一行没有自己的图也会读到它。
 * 还没提交的导入写在 `stage-` 开头的暂存文件里，标识就是名字里的那段随机值。
 */
class AvatarStore(private val root: File) {
    /**
     * 写入立绘；目录不存在就建。
     *
     * 先写到临时文件再换上：writeBytes 写到一半抛异常会把半截内容留在目标文件上。
     * 失败时删掉临时文件，已经在的立绘不动。
     * 进程在写完前被杀掉时这段 catch 走不到，临时文件留给 [discardInterrupted]。
     */
    fun write(
        portraitKey: String,
        png: ByteArray,
    ) {
        root.mkdirs()
        val target = fileOf(portraitKey)
        val temp = File(root, portraitKey + TMP_SUFFIX)
        writeAtomically(temp, target, png)
    }

    /**
     * 把这次导入的原图先落到只有它自己知道的文件上。
     *
     * 大文件写在事务外面：事务里只做一次改名，数据库锁不会盖住整张图的写入。
     * 返回值上的 [StagedPortrait.key] 就是改名后的文件名，并会写进同一行角色。
     * 进程若在改名前被杀掉，留下的就是这个暂存或它的 `.png.tmp`，启动清理认得这两个名字。
     */
    fun stage(png: ByteArray): StagedPortrait {
        root.mkdirs()
        val key = UUID.randomUUID().toString()
        val staged = File(root, STAGE_PREFIX + key + PNG_SUFFIX)
        // 名字已经以 .png 结尾，再加 .tmp 就是启动清理认得的 .png.tmp。
        val temp = File(root, staged.name + ".tmp")
        writeAtomically(temp, staged, png)
        return StagedPortrait(this, staged, key)
    }

    private fun writeAtomically(
        temp: File,
        target: File,
        png: ByteArray,
    ) {
        try {
            temp.writeBytes(png)
            moveIntoPlace(temp, target)
        } catch (failure: IOException) {
            temp.delete()
            throw failure
        }
    }

    internal fun moveIntoPlace(
        temp: File,
        target: File,
    ) {
        val from = temp.toPath()
        val to = target.toPath()
        val moved =
            runCatching {
                Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
        // 同一目录里换文件。原子替换不可用时再普通覆盖；临时文件还在，失败仍由调用方删掉。
        if (moved.exceptionOrNull() is AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        } else {
            moved.getOrThrow()
        }
    }

    /**
     * 读立绘。没有标识、或文件不在，就返回 null。
     * 标识为空时不去翻 `{id}.png`：那张图可能是一次失败导入留下的，角色 id 已经被复用。
     */
    fun read(portraitKey: String?): ByteArray? {
        val file = portraitKey?.let(::fileOf) ?: return null
        return if (file.isFile) file.readBytes() else null
    }

    /**
     * 删掉这个标识的立绘和没换上的临时文件。
     *
     * 只给已经落库的角色用（用户删除），调用方要先从行上拿标识。
     * 标识为空表示这行没有图，算已经删干净，不会去碰别的文件。
     * 返回文件是不是已经不在。本来没有也算成功；删不掉（返回 false）调用方就不能说已经清干净。
     */
    fun delete(portraitKey: String?): Boolean {
        val key = portraitKey ?: return true
        val temp = File(root, key + TMP_SUFFIX)
        return remove(fileOf(key)) && remove(temp)
    }

    /**
     * 清掉中断导入留下的立绘。
     *
     * 正式文件在数据库事务提交前就可能已经改好名。进程若在提交前被杀掉，角色行会回滚，
     * 图片就没有主人。[livePortraitKeys] 里的标识不动。旧版本的 `{id}.png` 若还要认领，
     * 调用方得先把那个 id 放进这个集合，否则数字文件名会被当成没主人的图。
     * `stage-` 暂存和一切临时文件都删：它们还没有主人。正在导入的暂存不能跟这次清理重叠，
     * 所以导入要等这一轮结束，这一轮也只在启动时跑一次。
     */
    fun discardInterrupted(livePortraitKeys: Set<String>) {
        val files = root.listFiles() ?: return
        for (file in files) {
            if (stale(file.name, livePortraitKeys)) file.delete()
        }
    }

    private fun stale(
        name: String,
        livePortraitKeys: Set<String>,
    ): Boolean {
        val temp = name.endsWith(TMP_SUFFIX)
        val staged = name.startsWith(STAGE_PREFIX) && name.endsWith(PNG_SUFFIX)
        val portrait = name.endsWith(PNG_SUFFIX) && !temp
        val orphan = portrait && !staged && name.removeSuffix(PNG_SUFFIX) !in livePortraitKeys
        return temp || staged || orphan
    }

    internal fun remove(file: File): Boolean = !file.exists() || file.delete()

    internal fun fileOf(portraitKey: String): File = File(root, portraitKey + PNG_SUFFIX)

    private companion object {
        const val PNG_SUFFIX = ".png"
        const val TMP_SUFFIX = ".png.tmp"
        const val STAGE_PREFIX = "stage-"
    }
}
