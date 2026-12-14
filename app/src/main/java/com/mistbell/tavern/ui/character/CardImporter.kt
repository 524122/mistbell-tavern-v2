package com.mistbell.tavern.ui.character

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.StagedPortrait
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.PngCodec
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 一次角色卡导入：角色行、立绘、内嵌世界书要么都落下，要么都撤掉。
 *
 * 角色和世界书写在同一个 [CharacterRepository.transaction] 里。原图先写到本次独占的暂存文件，
 * 标识写进角色行，再在事务的最后一步改名为 `{key}.png`。进程若在事务返回前被杀掉，
 * Room 下次打开数据库会丢掉未提交的行；暂存或已经改名、但没有角色行的图片，由启动时的
 * [com.mistbell.tavern.di.AppContainer.recoverInterruptedImports] 清掉。
 *
 * 同一次进程里后一步失败时，行只由事务回滚，这里只删本次这个标识的文件。
 * 回滚会把 sqlite_sequence 一起撤掉，下一个插入会拿到同一个 id；按这个 id 删行或删 `{id}.png`
 * 就会删到已经成功的那次导入，没图的新角色也会在导出时读到留下的图。
 * 已经开始写角色行、可是 id 没有返回时，返回 [CardImportResult.SaveFailed]。PNG 和 JSON 一样。
 * 这次自己的立绘文件删不掉时返回 [CardImportResult.CleanupFailed]，不能假装已经撤销。
 * 协程取消照样抛出，不记成导入失败。
 *
 * [awaitReady] 用来等启动清理结束再写暂存。清理还在跑时写进去的 `stage-` 文件会被当成中断残留删掉。
 * 缺省什么都不等，单测和自带目录的设备测试不用启动那一轮清理。
 */
class CardImporter(
    private val characters: CharacterRepository,
    private val worldBooks: WorldBookRepository,
    private val avatars: AvatarStore,
    private val awaitReady: suspend () -> Unit = {},
) {
    suspend fun import(bytes: ByteArray): CardImportResult {
        awaitReady()
        val card = StCardCodec.read(bytes) ?: return CardImportResult.NotACard
        return commit(card, bytes)
    }

    private suspend fun commit(
        card: CharacterCard,
        bytes: ByteArray,
    ): CardImportResult {
        return when (val attempted = attempt(card, bytes)) {
            Attempt.Imported -> CardImportResult.Imported
            is Attempt.Failed -> unwind(attempted)
        }
    }

    private suspend fun attempt(
        card: CharacterCard,
        bytes: ByteArray,
    ): Attempt {
        val draft = Draft()
        val staged = stageOf(bytes)
        draft.owned = staged.getOrNull()
        val failure = staged.exceptionOrNull() ?: persist(card, draft)
        return if (failure == null) Attempt.Imported else Attempt.Failed(draft, failure)
    }

    private fun stageOf(bytes: ByteArray): Result<StagedPortrait?> =
        runCatching { if (PngCodec.isPng(bytes)) avatars.stage(bytes) else null }

    private suspend fun persist(
        card: CharacterCard,
        draft: Draft,
    ): Throwable? {
        // 暂存已经结束才算开始写库。写库前失败（例如立绘目录建不出来）没有角色行可说写入失败。
        draft.triedToInsert = true
        return runCatching {
            characters.transaction {
                val id = save(card, draft.owned?.key)
                draft.characterId = id
                val book = card.characterBook?.let { WorldBookParser.parse(it) }
                worldBooks.replaceForCharacter(id, book)
                // 标识先落在这一行上，再把暂存改成 `{key}.png`。提交失败时行和标识一起回滚，
                // 这里只删这个标识的文件。按角色 id 删会碰到复用了同一个 id 的下一次导入。
                draft.owned?.publish()
            }
        }.exceptionOrNull()
    }

    private suspend fun save(
        card: CharacterCard,
        portraitKey: String?,
    ): Long {
        val now = System.currentTimeMillis()
        return characters.save(
            CharacterEntity(
                name = card.name.ifBlank { UNNAMED },
                cardJson = CardJson.canonical(card),
                createdAt = now,
                updatedAt = now,
                portraitKey = portraitKey,
            ),
        )
    }

    private suspend fun unwind(failed: Attempt.Failed): CardImportResult {
        val cleaned = withContext(NonCancellable) { failed.draft.owned?.discard() ?: true }
        val failure = failed.failure
        if (failure is CancellationException) throw failure
        if (failure is Error) throw failure
        val insertMissed = failed.draft.triedToInsert && failed.draft.characterId == null
        return when {
            !cleaned -> CardImportResult.CleanupFailed
            insertMissed -> CardImportResult.SaveFailed
            else -> CardImportResult.RolledBack
        }
    }

    private class Draft {
        var characterId: Long? = null
        var triedToInsert = false
        var owned: StagedPortrait? = null
    }

    private sealed interface Attempt {
        data object Imported : Attempt

        class Failed(
            val draft: Draft,
            val failure: Throwable,
        ) : Attempt
    }

    private companion object {
        const val UNNAMED = "未命名角色"
    }
}

/**
 * 导入的结局。
 *
 * [RolledBack] 才表示角色行已由事务撤掉，这次自己的立绘文件也已删掉，可以再导一次。
 * [SaveFailed] 表示已经尝试写角色行，可是 id 没有返回。有没有立绘都一样。
 * [CleanupFailed] 表示这次自己的立绘文件删不掉。不会按角色 id 去删行或立绘。
 */
enum class CardImportResult {
    NotACard,
    Imported,
    RolledBack,
    SaveFailed,
    CleanupFailed,
}
