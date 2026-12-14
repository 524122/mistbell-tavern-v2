package com.mistbell.tavern.data.avatar

import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 旧版本的立绘文件名是角色 id。标识列补上之后，启动清扫前要先把这种文件认领到新标识上。
 */
class LegacyPortraitTest {
    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun tearDown() {
        legacyPortraitKeyOverride = null
        LegacyPortraitKeep.clear()
    }

    @Test
    fun adoptsALegacyFileBeforeTheSweepDeletesIt() =
        runTest {
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val characters = CharacterRepository(FakeCharacterDao())
            characters.save(character())
            root.mkdirs()
            File(root, "1.png").writeBytes(byteArrayOf(1, 2, 3))
            File(root, "orphan.png").writeBytes(byteArrayOf(9))
            File(root, "note.txt").writeBytes(byteArrayOf(5))

            store.discardInterrupted(retainedPortraitKeys(characters, store))

            val saved = requireNotNull(characters.get(1))
            val key = requireNotNull(saved.portraitKey)
            assertArrayEquals(byteArrayOf(1, 2, 3), store.read(key))
            assertFalse(File(root, "1.png").exists())
            assertFalse(File(root, "orphan.png").exists())
            assertTrue(File(root, "note.txt").exists())
            assertTrue(File(root, "$key.png").isFile)
        }

    @Test
    fun keepsTheLegacyFileWhenTheRowCannotBeUpdated() =
        runTest {
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val dao = FakeCharacterDao()
            val characters = CharacterRepository(dao)
            characters.save(character())
            root.mkdirs()
            File(root, "1.png").writeBytes(byteArrayOf(1, 2, 3))
            dao.failAssign = true

            store.discardInterrupted(retainedPortraitKeys(characters, store))

            assertNull(characters.get(1)?.portraitKey)
            assertArrayEquals(byteArrayOf(1, 2, 3), File(root, "1.png").readBytes())
            val pngs = root.listFiles()?.filter { it.isFile && it.name.endsWith(".png") }.orEmpty()
            assertEquals(listOf("1.png"), pngs.map { it.name })
        }

    @Test
    fun keepsAKeyWrittenWhileTheLegacyFileIsCopied() =
        runTest {
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val dao = FakeCharacterDao()
            val characters = CharacterRepository(dao)
            characters.save(character())
            root.mkdirs()
            File(root, "1.png").writeBytes(byteArrayOf(1, 2, 3))
            File(root, "user-key.png").writeBytes(byteArrayOf(7, 7))
            dao.stealKey = "user-key"

            store.discardInterrupted(retainedPortraitKeys(characters, store))

            assertEquals("user-key", characters.get(1)?.portraitKey)
            assertArrayEquals(byteArrayOf(7, 7), store.read("user-key"))
            assertFalse(File(root, "1.png").exists())
            val pngs = root.listFiles()?.filter { it.isFile && it.name.endsWith(".png") }.orEmpty()
            assertEquals(listOf("user-key.png"), pngs.map { it.name })
        }

    @Test
    fun leavesADeletedCharacterDeleted() =
        runTest {
            val root = File(folder.root, "avatars")
            val store = AvatarStore(root)
            val dao = FakeCharacterDao()
            val characters = CharacterRepository(dao)
            characters.save(character())
            root.mkdirs()
            File(root, "1.png").writeBytes(byteArrayOf(1, 2, 3))
            dao.deleteOnAssign = true

            store.discardInterrupted(retainedPortraitKeys(characters, store))

            assertNull(characters.get(1))
            assertEquals(0, characters.count())
            val pngs = root.listFiles()?.filter { it.isFile && it.name.endsWith(".png") }.orEmpty()
            assertEquals(emptyList<String>(), pngs.map { it.name })
        }

    private fun character() =
        CharacterEntity(
            id = 1,
            name = "旧",
            cardJson = "{}",
            createdAt = 0,
            updatedAt = 0,
        )

    private class FakeCharacterDao : CharacterDao {
        private val rows = mutableListOf<CharacterEntity>()
        var failAssign = false
        var stealKey: String? = null
        var deleteOnAssign = false

        override fun observeAll(): Flow<List<CharacterEntity>> = flowOf(rows.toList())

        override suspend fun getById(id: Long): CharacterEntity? = rows.firstOrNull { it.id == id }

        override suspend fun findByName(name: String): CharacterEntity? = rows.firstOrNull { it.name == name }

        override suspend fun listWithoutPortrait(): List<CharacterEntity> = rows.filter { it.portraitKey == null }

        override suspend fun listPortraitKeys(): List<String> = rows.mapNotNull { it.portraitKey }

        override suspend fun assignPortraitKey(
            id: Long,
            key: String,
        ): Int {
            if (failAssign) throw IOException("disk full")
            val stolen = stealKey
            val index = rows.indexOfFirst { it.id == id }
            val updated =
                when {
                    deleteOnAssign -> {
                        rows.removeAll { it.id == id }
                        false
                    }
                    stolen != null -> {
                        if (index >= 0) rows[index] = rows[index].copy(portraitKey = stolen)
                        false
                    }
                    index >= 0 && rows[index].portraitKey == null -> {
                        rows[index] = rows[index].copy(portraitKey = key)
                        true
                    }
                    else -> false
                }
            return if (updated) 1 else 0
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
            return id
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun count(): Int = rows.size
    }
}
