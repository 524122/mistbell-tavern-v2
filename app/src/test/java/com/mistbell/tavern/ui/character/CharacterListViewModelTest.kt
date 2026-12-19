package com.mistbell.tavern.ui.character

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.LegacyPortraitKeep
import com.mistbell.tavern.data.avatar.legacyPortraitKeyOverride
import com.mistbell.tavern.data.avatar.retainedPortraitKeys
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 导出要等旧立绘认领完，再按角色 id 读库。
 * 列表快照可以一直停在认领前，那时标识是空的，按它导出会写成占位图。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CharacterListViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        legacyPortraitKeyOverride = null
        LegacyPortraitKeep.clear()
    }

    @Test
    fun exportWaitsForRecoveryThenReadsTheStoredPortrait() =
        runTest {
            val card = CharacterCard(name = "雾铃")
            val storedPng = StCardCodec.write(CharacterCard(name = "别的"), null)
            val dao = ListingDao()
            val repository = CharacterRepository(dao)
            val id =
                repository.save(
                    CharacterEntity(
                        name = card.name,
                        cardJson = CardJson.canonical(card),
                        createdAt = 0,
                        updatedAt = 0,
                    ),
                )
            val store = AvatarStore(File(folder.root, "avatars"))
            store.write(PORTRAIT_KEY, storedPng)
            val gate = CompletableDeferred<Unit>()
            val viewModel =
                CharacterListViewModel(
                    repository,
                    WorldBookRepository(UnusedWorldBookDao()),
                    store,
                ) {
                    gate.await()
                    dao.assignPortraitKey(id, PORTRAIT_KEY)
                }
            val collector = launch { viewModel.characters.collect { } }
            yield()
            assertNull(viewModel.characters.value.single().portraitKey)

            val exported = async { viewModel.exportBytes(id) }
            yield()
            assertTrue(exported.isActive)
            assertNull(viewModel.characters.value.single().portraitKey)

            gate.complete(Unit)
            val bytes = requireNotNull(exported.await())
            assertNull(viewModel.characters.value.single().portraitKey)
            assertArrayEquals(StCardCodec.write(card, storedPng), bytes)
            assertFalse(bytes.contentEquals(StCardCodec.write(card, null)))
            collector.cancel()
        }

    @Test
    fun exportReadsTheLegacyFileWhenCopyingItFails() =
        runTest {
            val card = CharacterCard(name = "雾铃")
            val legacyPng = StCardCodec.write(CharacterCard(name = "别的"), null)
            val dao = ListingDao()
            val repository = CharacterRepository(dao)
            val id =
                repository.save(
                    CharacterEntity(
                        name = card.name,
                        cardJson = CardJson.canonical(card),
                        createdAt = 0,
                        updatedAt = 0,
                    ),
                )
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            store.write(id.toString(), legacyPng)
            val blocked = File(root, "$BLOCKED.png")
            blocked.mkdirs()
            File(blocked, "held").writeBytes(byteArrayOf(1))
            legacyPortraitKeyOverride = { BLOCKED }
            val viewModel =
                CharacterListViewModel(
                    repository,
                    WorldBookRepository(UnusedWorldBookDao()),
                    store,
                ) {
                    store.discardInterrupted(retainedPortraitKeys(repository, store))
                }

            val bytes = requireNotNull(viewModel.exportBytes(id))

            assertNull(repository.get(id)?.portraitKey)
            assertArrayEquals(legacyPng, File(root, "$id.png").readBytes())
            assertArrayEquals(StCardCodec.write(card, legacyPng), bytes)
            assertFalse(bytes.contentEquals(StCardCodec.write(card, null)))
        }

    @Test
    fun deleteRemovesTheUnclaimedLegacyPortrait() =
        runTest {
            val dao = ListingDao()
            val repository = CharacterRepository(dao)
            val id = repository.save(character())
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            store.write(id.toString(), byteArrayOf(1, 2, 3))
            store.write(KEPT, byteArrayOf(9))
            val viewModel = viewModel(repository, store)

            viewModel.delete(id)
            yield()

            assertNull(repository.get(id))
            assertFalse(File(root, "$id.png").exists())
            assertArrayEquals(byteArrayOf(9), store.read(KEPT))
        }

    @Test
    fun failedPortraitDeleteIsRemovedByTheNextSweep() =
        runTest {
            val dao = ListingDao()
            val repository = CharacterRepository(dao)
            val id = repository.save(character())
            assertTrue(repository.assignPortraitKey(id, STUCK))
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val stuck = File(root, "$STUCK.png")
            assertTrue(stuck.mkdirs())
            assertTrue(File(stuck, "keep").createNewFile())
            val viewModel = viewModel(repository, store)

            viewModel.delete(id)
            yield()

            assertNull(repository.get(id))
            assertTrue(stuck.exists())
            assertTrue(File(stuck, "keep").delete())
            val retained = retainedPortraitKeys(repository, store)
            assertFalse(retained.contains(STUCK))
            store.discardInterrupted(retained)
            assertFalse(stuck.exists())
        }

    @Test
    fun failedLegacyPortraitIsRemovedByTheNextSweep() =
        runTest {
            val dao = ListingDao()
            val repository = CharacterRepository(dao)
            val id = repository.save(character())
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val legacy = File(root, "$id.png")
            assertTrue(legacy.mkdirs())
            assertTrue(File(legacy, "keep").createNewFile())
            val viewModel = viewModel(repository, store)

            viewModel.delete(id)
            yield()

            assertNull(repository.get(id))
            assertNull(repository.listPortraitKeys().firstOrNull())
            assertTrue(legacy.exists())
            assertTrue(File(legacy, "keep").delete())
            store.discardInterrupted(retainedPortraitKeys(repository, store))
            assertFalse(legacy.exists())
        }

    private fun character() =
        CharacterEntity(
            name = "旧",
            cardJson = "{}",
            createdAt = 0,
            updatedAt = 0,
        )

    private fun viewModel(
        repository: CharacterRepository,
        store: AvatarStore,
    ) = CharacterListViewModel(repository, WorldBookRepository(UnusedWorldBookDao()), store)

    private class ListingDao : CharacterDao {
        private val rows = mutableListOf<CharacterEntity>()
        private val listed = MutableStateFlow<List<CharacterEntity>>(emptyList())

        override fun observeAll(): Flow<List<CharacterEntity>> = listed

        override suspend fun getById(id: Long): CharacterEntity? = rows.firstOrNull { it.id == id }

        override suspend fun findByName(name: String): CharacterEntity? = rows.firstOrNull { it.name == name }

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
            val id = if (entity.id == 0L) rows.size + 1L else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            listed.value = rows.map { it.copy() }
            return id
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun count(): Int = rows.size
    }

    private class UnusedWorldBookDao : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = 0

        override suspend fun deleteByCharacter(characterId: Long) = Unit

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private companion object {
        const val PORTRAIT_KEY = "adopted-key"
        const val BLOCKED = "copy-blocked"
        const val KEPT = "still-used"
        const val STUCK = "stuck-key"
    }
}
