package com.mistbell.tavern.data.interop

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.ui.character.CardImportResult
import com.mistbell.tavern.ui.character.CardImporter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 用一张真实插画走导入和导出。
 *
 * 手工拼的 PNG 只有空的 IDAT，看不出立绘有没有被 64×64 占位图换掉。
 * 这里对照宽高和压缩后的图像块：块没变，画面就还是这张图。
 */
class RealPortraitRoundTripTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keepsThisPortraitThroughImportAndExport() =
        runTest {
            val portrait = portrait()
            val size = ihdrSize(portrait)
            assertTrue(size.first > PLACEHOLDER_SIZE && size.second > PLACEHOLDER_SIZE)
            val cardPng = StCardCodec.write(card(), portrait)

            assertSamePicture(portrait, cardPng)
            assertEquals(CARD_NAME, StCardCodec.read(cardPng)?.name)

            val avatars = AvatarStore(File(folder.root, "avatars"))
            val characters = CharacterRepository(FakeCharacterDao())
            val importer = CardImporter(characters, WorldBookRepository(FakeWorldBookDao()), avatars)
            assertEquals(CardImportResult.Imported, importer.import(cardPng))
            val stored =
                requireNotNull(avatars.read(requireNotNull(characters.findByName(CARD_NAME)).portraitKey))
            assertArrayEquals(cardPng, stored)

            val exported = StCardCodec.write(requireNotNull(StCardCodec.read(stored)), stored)
            assertSamePicture(portrait, exported)
            assertEquals(CARD_NAME, StCardCodec.read(exported)?.name)
        }

    private fun assertSamePicture(
        portrait: ByteArray,
        cardPng: ByteArray,
    ) {
        assertEquals(ihdrSize(portrait), ihdrSize(cardPng))
        assertArrayEquals(idat(portrait), idat(cardPng))
    }

    private fun portrait(): ByteArray {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/portrait.png"))
        return stream.use { it.readBytes() }
    }

    private fun card() = CharacterCard(name = CARD_NAME, firstMessage = "铃响了。")

    private fun idat(png: ByteArray): ByteArray {
        val parts = chunksOf(png).filter { it.first == "IDAT" }.map { it.second }
        val merged = ByteArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) {
            part.copyInto(merged, offset)
            offset += part.size
        }
        return merged
    }

    private class FakeCharacterDao : CharacterDao {
        private val rows = mutableListOf<CharacterEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<CharacterEntity>> = flowOf(rows.toList())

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
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun count(): Int = rows.size
    }

    private class FakeWorldBookDao : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = 1

        override suspend fun deleteByCharacter(characterId: Long) = Unit

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private companion object {
        const val CARD_NAME = "雾铃"
        const val PLACEHOLDER_SIZE = 64
    }
}
