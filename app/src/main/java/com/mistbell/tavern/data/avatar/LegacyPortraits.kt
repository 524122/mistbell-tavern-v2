package com.mistbell.tavern.data.avatar

import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * 单测把新文件名定死，才能预先放一个目录挡住复制。生产环境保持空。
 */
internal var legacyPortraitKeyOverride: (() -> String)? = null

/**
 * 已经装过的立绘还有叫 `{角色 id}.png` 的。标识列是后加的，SQL 迁移看不见这些文件。
 * 启动清扫若直接按标识删，数字文件名不在集合里，已经导入成功的旧图会被当成没主人的文件删掉。
 * 所以先认领：抄到新的标识文件，只在这行的标识还空着时写上，再删旧文件。
 * 条件更新而不是整行替换：替换会先删掉角色行，会话、消息和世界书会级联删除。
 * 受影响行数是 0 时不留下数字文件名：这行已经没了，或者用户已经写过别的标识。
 * 写回抛错才留下旧文件，下一轮再试。多出来的标识文件没有入库，随后的清扫会删掉。
 * 删旧文件放在写回成功之后：进程若死在中间，磁盘上还留着唯一的一份。
 */
internal suspend fun retainedPortraitKeys(
    characters: CharacterRepository,
    avatars: AvatarStore,
): Set<String> {
    val keepLegacyNames = mutableSetOf<String>()
    for (character in characters.listWithoutPortrait()) {
        adoptLegacy(characters, character, avatars, keepLegacyNames)
    }
    return characters.listPortraitKeys().toSet() + keepLegacyNames
}

private suspend fun adoptLegacy(
    characters: CharacterRepository,
    character: CharacterEntity,
    avatars: AvatarStore,
    keepLegacyNames: MutableSet<String>,
) {
    val legacy = avatars.fileOf(character.id.toString())
    if (!legacy.isFile) return
    val key = legacyPortraitKeyOverride?.invoke() ?: UUID.randomUUID().toString()
    val copied = runCatching { avatars.write(key, legacy.readBytes()) }
    rethrowIfFatal(copied.exceptionOrNull())
    if (copied.isFailure) {
        keepLegacy(character.id, keepLegacyNames)
        return
    }
    val assigned = runCatching { characters.assignPortraitKey(character.id, key) }
    rethrowIfFatal(assigned.exceptionOrNull())
    if (assigned.getOrNull() == true) {
        avatars.remove(legacy)
    } else if (assigned.isFailure) {
        keepLegacy(character.id, keepLegacyNames)
    }
}

private fun keepLegacy(
    id: Long,
    keepLegacyNames: MutableSet<String>,
) {
    keepLegacyNames += id.toString()
    LegacyPortraitKeep.retain(id)
}

private fun rethrowIfFatal(failure: Throwable?) {
    if (failure is CancellationException) throw failure
    if (failure is Error) throw failure
}

/**
 * 这次启动里，旧图复制或写回失败、但 `{id}.png` 仍留着的角色。
 * 标识还是空的。导出若只按标识取图，就会写成占位图并提示成功。
 * 只认这里记下的 id。标识为空就去读 `{id}.png`，会让后来复用这个 id、自己没有图的角色读到别人的文件。
 */
internal object LegacyPortraitKeep {
    private val ids = mutableSetOf<Long>()

    fun retain(id: Long) {
        ids += id
    }

    fun contains(id: Long): Boolean = id in ids

    fun clear() {
        ids.clear()
    }
}
