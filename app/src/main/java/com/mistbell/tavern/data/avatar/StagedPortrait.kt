package com.mistbell.tavern.data.avatar

import java.io.File

/**
 * 一次导入自己的立绘暂存。
 *
 * [key] 是这次立绘的文件名。它会写进角色行，也会在事务最后一步变成 `{key}.png`。
 * 失败时只删这一份：还没改名的暂存，以及已经改好名的那份。
 * 不能按角色 id 去删：事务回滚后 SQLite 会把同一个 id 发给下一次插入，那时这个文件可能已经是别人的立绘。
 */
class StagedPortrait internal constructor(
    private val store: AvatarStore,
    internal val file: File,
    val key: String,
) {
    private var published: File? = null

    /** 事务里最后一步：换成 `{key}.png`。换不上就抛出去，让事务回滚。 */
    fun publish() {
        val target = store.fileOf(key)
        store.moveIntoPlace(file, target)
        published = target
    }

    /**
     * 这次导入自己的两处文件都删掉。文件已经不在也算清掉。
     * 删不掉就返回 false，调用方不能说已经撤销。
     */
    fun discard(): Boolean {
        val publishedGone = published?.let(store::remove) ?: true
        val stagedGone = store.remove(file)
        return publishedGone && stagedGone
    }
}
