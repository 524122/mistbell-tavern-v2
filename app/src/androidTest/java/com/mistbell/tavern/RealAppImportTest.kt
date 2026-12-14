package com.mistbell.tavern

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.ui.character.CardImportResult
import com.mistbell.tavern.ui.character.CardImporter
import com.mistbell.tavern.ui.character.CharacterListViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 用跟生产一样的 Room 事务和立绘目录跑一遍导入与导出。
 *
 * 为什么单独一个类：设备侧其他用例都用内存库加手搭的假 DAO，事务走的是"直接执行"的替身。
 * 单元测试证明不了 SQLite 真的会回滚，也证明不了孤儿立绘清理不会误删在用的立绘。
 *
 * 库和立绘目录都是这次测试自己建的，跑完只删它们。不按角色名去删用户库里的同名角色。
 */
@RunWith(AndroidJUnit4::class)
class RealAppImportTest {
    @Test
    fun importsThroughTheRealContainerAndSurvivesStartupRecovery() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val cardFile = File(context.filesDir, CARD_FILE_NAME)
            assumeTrue("先把原卡放到 " + cardFile.absolutePath, cardFile.isFile)
            val isolated = openIsolated(context)
            try {
                val viewModel =
                    CharacterListViewModel(
                        isolated.characters,
                        isolated.worldBooks,
                        isolated.avatars,
                    )
                // 跟界面打开列表时一样订着这份 StateFlow。导出按角色 id 读库，不读这份快照。
                val collector = launch { viewModel.characters.collect { } }
                val source = cardFile.readBytes()

                viewModel.importCard(context.contentResolver, Uri.fromFile(cardFile))
                val character = awaitCharacter(isolated.characters, CARD_NAME)
                assertArrayEquals(source, requireNotNull(isolated.avatars.read(character.portraitKey)))
                val book = isolated.worldBooks.getForCharacter(character.id)
                assertEquals(BOOK_NAME, book?.name)
                assertEquals(ENTRY_COUNT, book?.entries?.size)
                delay(SETTLE_MILLIS)
                assertNull(viewModel.importError.value)

                // 跟启动清理同一条路：有角色行的立绘要留下，没有主人的要清掉。
                val orphan = File(isolated.avatarDir, ORPHAN_NAME)
                orphan.writeBytes(byteArrayOf(1, 2, 3))
                isolated.avatars.discardInterrupted(isolated.characters.listPortraitKeys().toSet())

                assertTrue("没有角色行的立绘应当被清掉", !orphan.exists())
                assertArrayEquals(source, requireNotNull(isolated.avatars.read(character.portraitKey)))

                // 导出：立绘要跟着回去，不能变回 64×64 的占位图。
                val exported = requireNotNull(viewModel.exportBytes(character.id))
                assertEquals(imageSizeOf(source), imageSizeOf(exported))
                assertEquals(idatLengthOf(source), idatLengthOf(exported))

                viewModel.delete(character.id)
                awaitGone(isolated.characters, isolated.avatars, character.id, character.portraitKey)
                collector.cancel()
            } finally {
                isolated.close(context)
            }
        }

    @Test
    fun realRoomTransactionRollsBackTheCharacterWhenALaterStepThrows() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val isolated = openIsolated(context)
            try {
                // 正式立绘的文件名是随机标识，预先占用 1.png 挡不住改名。
                // 世界书这一步在角色插入之后、事务提交之前抛出，Room 会把角色行一起撤掉。
                val importer =
                    CardImporter(
                        isolated.characters,
                        WorldBookRepository(ThrowingWorldBookDao()),
                        isolated.avatars,
                    )

                val result = importer.import(StCardCodec.write(card(ROLLBACK_NAME)))

                assertEquals(CardImportResult.RolledBack, result)
                assertNull(isolated.characters.findByName(ROLLBACK_NAME))
            } finally {
                isolated.close(context)
            }
        }

    /** 单独的库和立绘目录。名字和路径都是这次生成的，关掉时只删这两个。 */
    private fun openIsolated(context: Context): Isolated {
        val name = "mistbell-test-" + UUID.randomUUID() + ".db"
        val database = AppDatabase.build(context, name)
        val avatarDir = File(context.cacheDir, "avatars-" + UUID.randomUUID())
        val avatars = AvatarStore(avatarDir)
        return Isolated(
            name = name,
            database = database,
            avatarDir = avatarDir,
            avatars = avatars,
            characters = CharacterRepository(database.characterDao(), RoomTransactionRunner(database)),
            worldBooks = WorldBookRepository(database.worldBookDao()),
        )
    }

    /** 导入是异步的（viewModelScope）：等到角色真的落库。 */
    private suspend fun awaitCharacter(
        characters: CharacterRepository,
        name: String,
    ): CharacterEntity =
        withTimeout(WAIT_MILLIS) {
            var found = characters.findByName(name)
            while (found == null) {
                delay(POLL_MILLIS)
                found = characters.findByName(name)
            }
            found
        }

    /** 删除也是异步的：等到角色行与立绘都没了。 */
    private suspend fun awaitGone(
        characters: CharacterRepository,
        avatars: AvatarStore,
        characterId: Long,
        portraitKey: String?,
    ) {
        withTimeout(WAIT_MILLIS) {
            while (characters.get(characterId) != null || avatars.read(portraitKey) != null) {
                delay(POLL_MILLIS)
            }
        }
    }

    /** PNG 的 IHDR 宽高：IHDR 必须是第一块，数据紧跟在签名与块头之后。 */
    private fun imageSizeOf(bytes: ByteArray): Pair<Int, Int> {
        val dataStart = PNG_SIGNATURE_BYTES + CHUNK_HEADER_BYTES
        return readInt(bytes, dataStart) to readInt(bytes, dataStart + INT_BYTES)
    }

    /** 第一个 IDAT 块的数据长度：立绘没被换掉的话，导出卡与原卡应当一致。 */
    private fun idatLengthOf(bytes: ByteArray): Int {
        var offset = PNG_SIGNATURE_BYTES
        while (offset + CHUNK_HEADER_BYTES <= bytes.size) {
            val length = readInt(bytes, offset)
            val type = String(bytes, offset + INT_BYTES, INT_BYTES, Charsets.ISO_8859_1)
            if (type == "IDAT") return length
            if (length < 0) return NOT_FOUND
            offset += CHUNK_HEADER_BYTES + length + INT_BYTES
        }
        return NOT_FOUND
    }

    private fun readInt(
        bytes: ByteArray,
        offset: Int,
    ): Int {
        var value = 0
        for (index in 0 until INT_BYTES) {
            value = (value shl SHIFT_8) or (bytes[offset + index].toInt() and BYTE_MASK)
        }
        return value
    }

    private fun card(name: String): CharacterCard = CharacterCard(name = name, description = "回滚测试用。")

    private class ThrowingWorldBookDao : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = throw IOException("disk full")

        override suspend fun deleteByCharacter(characterId: Long) {
            throw IOException("disk full")
        }
    }

    private class Isolated(
        val name: String,
        val database: AppDatabase,
        val avatarDir: File,
        val avatars: AvatarStore,
        val characters: CharacterRepository,
        val worldBooks: WorldBookRepository,
    ) {
        fun close(context: Context) {
            database.close()
            context.deleteDatabase(name)
            avatarDir.deleteRecursively()
        }
    }

    private companion object {
        const val CARD_NAME = "风见 幽香"
        const val BOOK_NAME = "风见 幽香（温柔）"
        const val ENTRY_COUNT = 19
        const val CARD_FILE_NAME = "real-card.png"
        const val ORPHAN_NAME = "999999.png"
        const val ROLLBACK_NAME = "回滚测试卡"
        const val PNG_SIGNATURE_BYTES = 8
        const val CHUNK_HEADER_BYTES = 8
        const val INT_BYTES = 4
        const val SHIFT_8 = 8
        const val BYTE_MASK = 0xFF
        const val NOT_FOUND = -1
        const val WAIT_MILLIS = 10_000L
        const val POLL_MILLIS = 50L
        const val SETTLE_MILLIS = 300L
    }
}
