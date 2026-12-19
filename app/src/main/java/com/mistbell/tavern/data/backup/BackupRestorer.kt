package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.StagedPortrait
import com.mistbell.tavern.data.repository.TransactionRunner
import kotlinx.coroutines.CancellationException

/**
 * 把一份备份写回本机。
 *
 * 两条原则：
 * - 一次恢复是一个事务。写到一半失败就整体回滚，本机的故事不会停在半截状态；
 * - 立绘是文件，不进事务。先写到本次独占的暂存文件，事务提交成功后才改名；
 *   事务回滚时把这次自己的文件删掉，不留下没主人的图。
 */
internal class BackupRestorer(
    private val store: BackupStore,
    private val writer: BackupWriter,
    private val extras: BackupExtraWriter,
    private val avatars: AvatarStore,
    private val transactions: TransactionRunner,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun restore(
        archive: BackupArchiveData,
        mode: RestoreMode,
    ): RestoreOutcome {
        val current = store.snapshot()
        val staged = stagePortraits(archive)
        val oldPortraits = oldPortraitKeys(current, mode)
        return try {
            val summary =
                transactions {
                    if (mode == RestoreMode.OVERWRITE) extras.clearAll()
                    val result = applyPayload(archive.payload, current, staged, mode)
                    staged.values.forEach { it.publish() }
                    result
                }
            removeOldPortraits(oldPortraits)
            RestoreOutcome.Restored(summary)
        } catch (cancelled: CancellationException) {
            discard(staged)
            throw cancelled
        } catch (failure: Exception) {
            discard(staged)
            RestoreOutcome.Failed(failure.message ?: "恢复失败")
        }
    }

    /**
     * 把备份里的立绘先写成暂存文件。
     *
     * 暂存文件的名字只有这次知道，不会撞上别的角色。
     */
    private fun stagePortraits(archive: BackupArchiveData): Map<String, StagedPortrait> {
        val staged = mutableMapOf<String, StagedPortrait>()
        for (character in archive.payload.characters) {
            val key = character.portraitKey ?: character.id.toString()
            val bytes = archive.portraits[key] ?: continue
            staged[key] = avatars.stage(bytes)
        }
        return staged
    }

    /** 覆盖恢复要删掉本机现有的立绘，先把标识记下来。 */
    private fun oldPortraitKeys(
        current: BackupPayload,
        mode: RestoreMode,
    ): List<String> {
        if (mode != RestoreMode.OVERWRITE) return emptyList()
        return current.characters.mapNotNull { it.portraitKey }
    }

    private suspend fun applyPayload(
        payload: BackupPayload,
        current: BackupPayload,
        staged: Map<String, StagedPortrait>,
        mode: RestoreMode,
    ): RestoreSummary {
        // 覆盖恢复先把本机角色清掉，名字也就没有冲突可言：恢复出来的角色该用原来的名字。
        // 合并恢复才要避开本机已有的名字。备份内部本来就重名的角色不改，见 resolveName。
        val localNames =
            if (mode == RestoreMode.OVERWRITE) {
                emptySet()
            } else {
                current.characters.map { it.name }.toSet()
            }
        val characterIds = writer.insertCharacters(payload.characters, staged, localNames)
        val bookIds = writer.insertWorldBooks(payload.worldBooks, characterIds)
        val conversationIds = writer.insertConversations(payload.conversations, characterIds)
        val messageIds = writer.insertMessages(payload.messages, conversationIds)
        // 备份里所有消息的 id：用来判断 turn_id 到底是不是一条消息引用。
        val sourceMessageIds = payload.messages.mapTo(mutableSetOf()) { it.id }
        writer.linkParents(payload.messages, messageIds)
        writer.restoreLeaves(payload.conversations, conversationIds, messageIds)
        writer.insertMemories(payload.memories, conversationIds, messageIds)
        writer.insertPlayEntries(payload.playEntries, conversationIds, messageIds, sourceMessageIds)
        writer.insertStoryBindings(payload.storyBindings, conversationIds)
        extras.insertBindings(payload.bindings, conversationIds, bookIds)
        extras.insertLedgers(payload.ledgers, conversationIds, messageIds)
        extras.insertSettings(payload.settings, mode, characterIds)
        return RestoreSummary(
            characters = characterIds.size,
            conversations = conversationIds.size,
            messages = messageIds.size,
            memories = payload.memories.size,
            playEntries = payload.playEntries.size,
        )
    }

    /** 这次恢复自己的立绘文件删掉。已经改名的也要删。 */
    private fun discard(staged: Map<String, StagedPortrait>) {
        staged.values.forEach { it.discard() }
    }

    /** 覆盖恢复后清掉本机原来的立绘。删不掉的留给启动清扫。 */
    private fun removeOldPortraits(keys: List<String>) {
        keys.forEach { avatars.delete(it) }
    }
}
