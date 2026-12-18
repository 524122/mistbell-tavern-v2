package com.mistbell.tavern.ui.character

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.interop.WorldBookJson
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.TransactionRunner
import com.mistbell.tavern.data.repository.WorldBookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 导入要么把角色、立绘、世界书都留下，要么一个都不留。
 * 角色行写不进去、或这次自己的暂存删不掉，都要单独报告，不能再说已经撤销。
 * 行只由事务撤掉。回滚后的 id 会被下一次插入复用，失败的导入不能按这个 id 删角色或立绘。
 */
class CardImporterTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun importsPngAvatarAndWorldBook() =
        runTest {
            val rig = rig()
            val png = StCardCodec.write(card())

            assertEquals(CardImportResult.Imported, rig.importer.import(png))

            val saved = rig.characters.findByName("林岚")
            assertEquals("林岚", saved?.name)
            assertArrayEquals(png, rig.avatars.read(requireNotNull(saved).portraitKey))
            assertEquals("雾钟", rig.worldBooks.getForCharacter(saved.id)?.name)
        }

    @Test
    fun importsJsonCardWithoutAnAvatar() =
        runTest {
            val rig = rig()
            val json = CardJson.canonical(card()).toByteArray(Charsets.UTF_8)

            assertEquals(CardImportResult.Imported, rig.importer.import(json))

            val saved = requireNotNull(rig.characters.findByName("林岚"))
            assertNull(saved.portraitKey)
            assertNull(rig.avatars.read(saved.portraitKey))
            assertEquals("雾钟", rig.worldBooks.getForCharacter(saved.id)?.name)
        }

    @Test
    fun rejectsBytesThatAreNotACard() =
        runTest {
            val rig = rig()

            assertEquals(CardImportResult.NotACard, rig.importer.import("hello".toByteArray()))

            assertEquals(0, rig.characters.count())
        }

    @Test
    fun rollsBackWhenTheAvatarCannotBeWritten() =
        runTest {
            val characters = CharacterRepository(FakeCharacterDao())
            val books = FakeWorldBookDao()
            val importer =
                CardImporter(
                    characters,
                    WorldBookRepository(books),
                    AvatarStore(folder.newFile("blocked")),
                )

            assertEquals(CardImportResult.RolledBack, importer.import(StCardCodec.write(card())))

            assertEquals(0, characters.count())
            assertEquals(0, books.writes)
        }

    @Test
    fun rollsBackAFailedWorldBookAndARetryImportsOnce() =
        runTest {
            val rig = rig()
            val png = StCardCodec.write(card())
            rig.books.failWrites = true

            assertEquals(CardImportResult.RolledBack, rig.importer.import(png))
            assertEquals(1, rig.books.writes)
            assertEquals(0, rig.characters.count())
            assertEquals(0, File(folder.root, "avatars").listFiles()?.size ?: 0)

            rig.books.failWrites = false
            assertEquals(CardImportResult.Imported, rig.importer.import(png))
            assertEquals(1, rig.characters.count())
            val saved = requireNotNull(rig.characters.findByName("林岚"))
            assertArrayEquals(png, rig.avatars.read(saved.portraitKey))
            assertEquals("雾钟", rig.worldBooks.getForCharacter(saved.id)?.name)
        }

    @Test
    fun reportsCleanupFailedWhenItsOwnPortraitCannotBeRemoved() =
        runTest {
            val rig = rig()
            rig.books.failWrites = true
            rig.characterDao.failDeletes = true
            rig.books.beforeFailure = {
                val staged =
                    File(folder.root, "avatars").listFiles()?.firstOrNull { it.name.startsWith("stage-") }
                checkNotNull(staged)
                check(staged.delete())
                check(staged.mkdir())
                check(File(staged, "keep").createNewFile())
            }

            try {
                assertEquals(CardImportResult.CleanupFailed, rig.importer.import(StCardCodec.write(card())))
                assertEquals(0, rig.characters.count())
                assertEquals(1, rig.books.writes)
            } finally {
                val root = File(folder.root, "avatars")
                root.listFiles()?.forEach { file ->
                    file.listFiles()?.forEach { child -> child.delete() }
                    file.delete()
                }
            }
        }

    @Test
    fun failedImportDoesNotDeleteACharacterThatReusedItsId() =
        runTest {
            val characterDao = FakeCharacterDao()
            val books = FakeWorldBookDao()
            val avatars = AvatarStore(File(folder.root, "avatars"))
            val png = StCardCodec.write(card())
            characterDao.failDeletes = true
            books.failWrites = true
            val importer =
                CardImporter(
                    CharacterRepository(
                        characterDao,
                        object : TransactionRunner {
                            override suspend fun <T> invoke(block: suspend () -> T): T {
                                val rows = characterDao.snapshot()
                                val nextId = characterDao.peekNextId()
                                val bookRows = books.snapshot()
                                val outcome = runCatching { block() }
                                val failure = outcome.exceptionOrNull()
                                if (failure != null) {
                                    characterDao.restore(rows, nextId)
                                    books.restore(bookRows)
                                    books.failWrites = false
                                    val reused =
                                        CardImporter(
                                            CharacterRepository(characterDao),
                                            WorldBookRepository(books),
                                            avatars,
                                        ).import(png)
                                    assertEquals(CardImportResult.Imported, reused)
                                    throw failure
                                }
                                return outcome.getOrThrow()
                            }
                        },
                    ),
                    WorldBookRepository(books),
                    avatars,
                )

            assertEquals(CardImportResult.RolledBack, importer.import(png))

            assertEquals(1, characterDao.count())
            val saved = requireNotNull(characterDao.findByName("林岚"))
            assertArrayEquals(png, avatars.read(saved.portraitKey))
            assertEquals("雾钟", WorldBookRepository(books).getForCharacter(saved.id)?.name)
            val names = File(folder.root, "avatars").list()?.toSet().orEmpty()
            assertEquals(setOf(requireNotNull(saved.portraitKey) + ".png"), names)
        }

    @Test
    fun reusedIdDoesNotExportAPortraitLeftByAFailedCommit() =
        runTest {
            val characterDao = FakeCharacterDao()
            val books = FakeWorldBookDao()
            val avatars = AvatarStore(File(folder.root, "avatars"))
            val png = StCardCodec.write(card())
            val importer =
                CardImporter(
                    CharacterRepository(characterDao, commitThenReuse(characterDao, books, avatars, png)),
                    WorldBookRepository(books),
                    avatars,
                )

            assertEquals(CardImportResult.RolledBack, importer.import(png))

            assertEquals(1, characterDao.count())
            val saved = requireNotNull(characterDao.findByName(NAME_WITHOUT_PORTRAIT))
            assertEquals(1L, saved.id)
            assertNull(saved.portraitKey)
            assertNull(avatars.read(saved.portraitKey))
            val left = File(folder.root, "avatars").list()?.filter { it.endsWith(".png") }.orEmpty()
            assertEquals(emptyList<String>(), left)
        }

    @Test
    fun importWaitsForRecoveryBeforeTouchingTheCard() =
        runTest {
            val rig = rig()
            val gate = CompletableDeferred<Unit>()
            var opened = false
            val importer =
                CardImporter(
                    CharacterRepository(rig.characterDao, RollingBack(rig.characterDao, rig.books)),
                    rig.worldBooks,
                    rig.avatars,
                ) {
                    gate.await()
                    opened = true
                }
            val job = launch { assertEquals(CardImportResult.NotACard, importer.import("hello".toByteArray())) }

            yield()
            assertTrue(job.isActive)
            assertFalse(opened)
            assertEquals(0, rig.characters.count())

            gate.complete(Unit)
            job.join()
            assertTrue(opened)
            assertEquals(0, File(folder.root, "avatars").listFiles()?.size ?: 0)
        }

    @Test
    fun reportsSaveFailedWhenTheCharacterCannotBeInserted() =
        runTest {
            val rig = rig()
            rig.characterDao.failInserts = true

            assertEquals(CardImportResult.SaveFailed, rig.importer.import(StCardCodec.write(card())))

            assertEquals(0, rig.characters.count())
            assertEquals(0, rig.books.writes)
            assertEquals(0, File(folder.root, "avatars").listFiles()?.size ?: 0)
        }

    @Test
    fun reportsSaveFailedWhenAJsonCardCannotBeInserted() =
        runTest {
            val rig = rig()
            rig.characterDao.failInserts = true
            val json = CardJson.canonical(card()).toByteArray(Charsets.UTF_8)

            assertEquals(CardImportResult.SaveFailed, rig.importer.import(json))

            assertEquals(0, rig.characters.count())
            assertEquals(0, rig.books.writes)
            assertEquals(0, File(folder.root, "avatars").listFiles()?.size ?: 0)
        }

    @Test
    fun rollsBackWhenThePortraitCannotBePublished() =
        runTest {
            val rig = rig()
            rig.books.beforeFailure = {
                val staged =
                    File(folder.root, "avatars").listFiles()?.firstOrNull { it.isFile && it.name.startsWith("stage-") }
                checkNotNull(staged)
                val key = staged.name.removePrefix("stage-").removeSuffix(".png")
                val blocked = File(staged.parentFile, "$key.png")
                check(blocked.mkdir())
                check(File(blocked, "keep").createNewFile())
            }

            try {
                assertEquals(CardImportResult.RolledBack, rig.importer.import(StCardCodec.write(card())))
                assertEquals(0, rig.characters.count())
            } finally {
                val root = File(folder.root, "avatars")
                root.listFiles()?.forEach { file ->
                    file.listFiles()?.forEach { child -> child.delete() }
                    file.delete()
                }
            }
        }

    @Test
    fun rethrowsCancellationWhileSavingTheCharacter() =
        runTest {
            val rig = rig()
            rig.characterDao.cancelOnInsert = true
            var cancelled = false

            try {
                rig.importer.import(StCardCodec.write(card()))
            } catch (ignored: CancellationException) {
                cancelled = true
            }

            assertTrue(cancelled)
            assertEquals(0, rig.characters.count())
            assertEquals(0, rig.books.writes)
        }

    @Test
    fun transactionDropsTheCharacterWithoutDeletingIt() =
        runTest {
            val characterDao = FakeCharacterDao()
            val books = FakeWorldBookDao()
            characterDao.failDeletes = true
            books.failWrites = true
            val avatars = AvatarStore(File(folder.root, "avatars"))
            val importer =
                CardImporter(
                    CharacterRepository(characterDao, RollingBack(characterDao, books)),
                    WorldBookRepository(books),
                    avatars,
                )

            assertEquals(CardImportResult.RolledBack, importer.import(StCardCodec.write(card())))

            assertEquals(0, characterDao.count())
            assertEquals(1, books.writes)
            assertEquals(0, File(folder.root, "avatars").listFiles()?.size ?: 0)
        }

    /**
     * 事务块本身成功（行写上了、立绘也改好名了），返回前再把库恢复成没提交。
     * 恢复之后、抛错之前插入一张没图的卡，让它用回同一个 id。这时上一张的文件还在磁盘上。
     */
    private fun commitThenReuse(
        characterDao: FakeCharacterDao,
        books: FakeWorldBookDao,
        avatars: AvatarStore,
        png: ByteArray,
    ): TransactionRunner =
        object : TransactionRunner {
            override suspend fun <T> invoke(block: suspend () -> T): T {
                val rows = characterDao.snapshot()
                val nextId = characterDao.peekNextId()
                val bookRows = books.snapshot()
                val outcome = runCatching { block() }
                val failure = outcome.exceptionOrNull()
                if (failure != null) throw failure
                val during = characterDao.snapshot()
                assertEquals(1, during.size)
                val publishedKey = during[0].portraitKey
                assertNotNull(publishedKey)
                val key = publishedKey ?: throw AssertionError("立绘标识没有写进行")
                characterDao.restore(rows, nextId)
                books.restore(bookRows)
                val json =
                    CardJson.canonical(card().copy(name = NAME_WITHOUT_PORTRAIT, characterBook = null))
                        .toByteArray(Charsets.UTF_8)
                val reused =
                    CardImporter(
                        CharacterRepository(characterDao),
                        WorldBookRepository(books),
                        avatars,
                    ).import(json)
                assertEquals(CardImportResult.Imported, reused)
                val saved = requireNotNull(characterDao.findByName(NAME_WITHOUT_PORTRAIT))
                assertEquals(1L, saved.id)
                assertNull(saved.portraitKey)
                val root = File(folder.root, "avatars")
                val pngs =
                    root.listFiles()?.filter { it.isFile && it.name.endsWith(".png") && !it.name.startsWith("stage-") }
                        .orEmpty()
                assertEquals(1, pngs.size)
                val leftover = pngs[0]
                assertEquals("$key.png", leftover.name)
                assertFalse(leftover.name == saved.id.toString() + ".png")
                assertArrayEquals(png, leftover.readBytes())
                assertNull(avatars.read(saved.portraitKey))
                val parsed = CardParser.parse(saved.cardJson)
                assertNotNull(parsed)
                val card = parsed ?: throw AssertionError("无图角色的卡读不出来")
                val exported = StCardCodec.write(card, avatars.read(saved.portraitKey))
                assertArrayEquals(StCardCodec.write(card, null), exported)
                assertFalse(exported.contentEquals(png))
                throw IOException("commit failed")
            }
        }

    private fun rig(): Rig {
        val characterDao = FakeCharacterDao()
        val books = FakeWorldBookDao()
        val avatars = AvatarStore(File(folder.root, "avatars"))
        return Rig(
            importer =
                CardImporter(
                    CharacterRepository(characterDao, RollingBack(characterDao, books)),
                    WorldBookRepository(books),
                    avatars,
                ),
            characterDao = characterDao,
            worldBooks = WorldBookRepository(books),
            avatars = avatars,
            books = books,
        )
    }

    private fun card() =
        CharacterCard(
            name = "林岚",
            characterBook =
                WorldBookJson.book(
                    WorldBook(
                        name = "雾钟",
                        entries = listOf(WorldBookEntry(uid = 1, content = "铃响了", keys = listOf("铃"))),
                    ),
                ),
        )

    private class Rig(
        val importer: CardImporter,
        val characterDao: FakeCharacterDao,
        val worldBooks: WorldBookRepository,
        val avatars: AvatarStore,
        val books: FakeWorldBookDao,
    ) {
        val characters = CharacterRepository(characterDao)
    }

    private class FakeCharacterDao : CharacterDao {
        private val rows = mutableListOf<CharacterEntity>()
        private var nextId = 1L
        var failInserts = false
        var failDeletes = false
        var cancelOnInsert = false

        override fun observeAll(): Flow<List<CharacterEntity>> = flowOf(rows.toList())

        override suspend fun getById(id: Long): CharacterEntity? = rows.firstOrNull { it.id == id }

        override suspend fun findByName(name: String): CharacterEntity? = rows.firstOrNull { it.name == name }

        override suspend fun updateCard(
            id: Long,
            name: String,
            cardJson: String,
            updatedAt: Long,
        ): Int {
            val index = rows.indexOfFirst { it.id == id }
            if (index < 0) return 0
            val row = rows[index]
            rows[index] = row.copy(name = name, cardJson = cardJson, updatedAt = updatedAt)
            return 1
        }

        override suspend fun upsert(entity: CharacterEntity): Long {
            if (cancelOnInsert) throw CancellationException("cancelled")
            if (failInserts) throw IOException("disk full")
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun deleteById(id: Long) {
            if (failDeletes) throw IOException("disk full")
            rows.removeAll { it.id == id }
        }

        override suspend fun count(): Int = rows.size

        override suspend fun listWithoutPortrait(): List<CharacterEntity> = rows.filter { it.portraitKey == null }

        override suspend fun listPortraitKeys(): List<String> = rows.mapNotNull { it.portraitKey }

        override suspend fun assignPortraitKey(
            id: Long,
            key: String,
        ): Int {
            val index = rows.indexOfFirst { it.id == id && it.portraitKey == null }
            if (index < 0) return 0
            rows[index] = rows[index].copy(portraitKey = key)
            return 1
        }

        fun snapshot(): List<CharacterEntity> = rows.toList()

        fun peekNextId(): Long = nextId

        fun restore(
            saved: List<CharacterEntity>,
            savedNextId: Long,
        ) {
            rows.clear()
            rows.addAll(saved)
            nextId = savedNextId
        }
    }

    private class FakeWorldBookDao : WorldBookDao {
        private val rows = mutableListOf<WorldBookEntity>()
        private var nextId = 1L
        var failWrites = false
        var writes = 0
        var beforeFailure: (() -> Unit)? = null

        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? {
            return rows.firstOrNull { it.characterId == characterId }
        }

        override suspend fun getById(id: Long): WorldBookEntity? = rows.firstOrNull { it.id == id }

        override suspend fun upsert(entity: WorldBookEntity): Long {
            writes += 1
            beforeFailure?.invoke()
            if (failWrites) throw IOException("disk full")
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun deleteByCharacter(characterId: Long) {
            rows.removeAll { it.characterId == characterId }
        }

        fun snapshot(): List<WorldBookEntity> = rows.toList()

        fun restore(saved: List<WorldBookEntity>) {
            rows.clear()
            rows.addAll(saved)
        }

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    /**
     * 假装 Room 的事务：块抛错就把两个表恢复到进入前。
     * 用来证明角色行是事务撤掉的，不是靠删除接口。
     */
    private class RollingBack(
        private val characters: FakeCharacterDao,
        private val books: FakeWorldBookDao,
    ) : TransactionRunner {
        override suspend fun <T> invoke(block: suspend () -> T): T {
            val charactersBefore = characters.snapshot()
            val nextId = characters.peekNextId()
            val booksBefore = books.snapshot()
            val outcome = runCatching { block() }
            val failure = outcome.exceptionOrNull()
            if (failure != null) {
                characters.restore(charactersBefore, nextId)
                books.restore(booksBefore)
                throw failure
            }
            return outcome.getOrThrow()
        }
    }

    private companion object {
        const val NAME_WITHOUT_PORTRAIT = "无图"
    }
}
