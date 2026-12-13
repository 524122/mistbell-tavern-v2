package com.mistbell.tavern.ui.character

import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.CharacterRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 已有角色的编辑只更新名称、卡和更新时间。
 * 加载时标识还是空的，保存不能把迁移随后写上的标识盖回去，也不能整行替换。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CharacterEditViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun editingKeepsThePortraitKey() =
        runTest {
            val repository = CharacterRepository(FakeCharacterDao())
            val id =
                repository.save(
                    CharacterEntity(
                        name = "林岚",
                        cardJson = CardJson.canonical(CharacterCard(name = "林岚")),
                        createdAt = 0,
                        updatedAt = 0,
                        portraitKey = PORTRAIT_KEY,
                    ),
                )
            val viewModel = CharacterEditViewModel(repository)
            viewModel.load(id)

            viewModel.save { }

            val saved = requireNotNull(repository.get(id))
            assertEquals(PORTRAIT_KEY, saved.portraitKey)
            assertEquals("林岚", saved.name)
        }

    @Test
    fun newCharacterHasNoPortraitKey() =
        runTest {
            val repository = CharacterRepository(FakeCharacterDao())
            val viewModel = CharacterEditViewModel(repository)
            viewModel.update { it.copy(name = "新") }

            viewModel.save { }

            assertNull(repository.findByName("新")?.portraitKey)
        }

    @Test
    fun editingAfterAdoptionKeepsTheNewKeyAndDoesNotReplaceTheRow() =
        runTest {
            val dao = FakeCharacterDao()
            val repository = CharacterRepository(dao)
            val id =
                repository.save(
                    CharacterEntity(
                        name = "林岚",
                        cardJson = CardJson.canonical(CharacterCard(name = "林岚")),
                        createdAt = CREATED_AT,
                        updatedAt = CREATED_AT,
                    ),
                )
            val viewModel = CharacterEditViewModel(repository)
            viewModel.load(id)
            dao.assignPortraitKey(id, PORTRAIT_KEY)
            viewModel.update { it.copy(name = "林岚改") }

            viewModel.save { }

            val saved = requireNotNull(repository.get(id))
            assertEquals(PORTRAIT_KEY, saved.portraitKey)
            assertEquals("林岚改", saved.name)
            assertEquals(CREATED_AT, saved.createdAt)
            assertFalse(dao.replacedExisting)
        }

    /** 名字空着不该存成「未命名角色」：拦住并提示，填了名字再存。 */
    @Test
    fun blankNameIsRejectedInsteadOfSavedAsUnnamed() =
        runTest {
            val repository = CharacterRepository(FakeCharacterDao())
            val viewModel = CharacterEditViewModel(repository)
            var saved = false

            viewModel.save { saved = true }
            assertFalse(saved)
            assertNotNull(viewModel.nameError.value)

            viewModel.update { it.copy(name = "   ") }
            viewModel.save { saved = true }
            assertFalse(saved)

            viewModel.update { it.copy(name = "  林岚  ") }
            viewModel.save { saved = true }
            assertTrue(saved)
            assertNull(viewModel.nameError.value)
            assertEquals("林岚", repository.findByName("林岚")?.name)
        }

    /** 改描述不该把「先起个名字」的提示抹掉。 */
    @Test
    fun editingTheDescriptionKeepsTheNameError() =
        runTest {
            val repository = CharacterRepository(FakeCharacterDao())
            val viewModel = CharacterEditViewModel(repository)
            viewModel.save { }
            assertNotNull(viewModel.nameError.value)

            viewModel.update { it.copy(description = "夜谈") }
            assertNotNull(viewModel.nameError.value)

            viewModel.update { it.copy(name = "林岚") }
            assertNull(viewModel.nameError.value)
        }

    /** 旧数据的卡里没有名字：按实体名填回去，只改一句描述也存得进去。 */
    @Test
    fun aLegacyCardWithoutANameFallsBackToTheEntityName() =
        runTest {
            val repository = CharacterRepository(FakeCharacterDao())
            val id =
                repository.save(
                    CharacterEntity(
                        name = "未命名角色",
                        cardJson = CardJson.canonical(CharacterCard()),
                        createdAt = 0,
                        updatedAt = 0,
                    ),
                )
            val viewModel = CharacterEditViewModel(repository)
            viewModel.load(id)
            assertEquals("未命名角色", viewModel.card.value.name)

            viewModel.update { it.copy(description = "夜谈") }
            var saved = false
            viewModel.save { saved = true }
            assertTrue(saved)
            assertNull(viewModel.nameError.value)
        }

    private class FakeCharacterDao : CharacterDao {
        private val rows = mutableListOf<CharacterEntity>()
        private var nextId = 1L
        var replacedExisting = false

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
            if (entity.id != 0L && rows.any { it.id == entity.id }) replacedExisting = true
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

    private companion object {
        const val PORTRAIT_KEY = "kept-portrait"
        const val CREATED_AT = 5L
    }
}
