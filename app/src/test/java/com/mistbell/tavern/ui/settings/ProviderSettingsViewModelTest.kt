package com.mistbell.tavern.ui.settings

import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 非法地址不能进库。OkHttp 要到发送时才拒绝它，那时应用会直接崩。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProviderSettingsViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun saveRejectsAnAddressOkHttpWouldRefuse() =
        runTest {
            val dao = FakeProviderDao()
            val viewModel = ProviderSettingsViewModel(ProviderRepository(dao, FakeSecrets()))

            val accepted = viewModel.save(provider("not a url"), "sk-test")

            assertFalse(accepted)
            assertTrue(dao.saved.isEmpty())
            assertEquals("接口地址要写成 http 或 https 链接。", viewModel.urlError.value)
        }

    @Test
    fun saveKeepsAUsableAddressAndTrimsIt() =
        runTest {
            val dao = FakeProviderDao()
            val secrets = FakeSecrets()
            val viewModel = ProviderSettingsViewModel(ProviderRepository(dao, secrets))

            val accepted = viewModel.save(provider("  http://127.0.0.1:11434/v1  "), "sk-test")

            assertTrue(accepted)
            assertNull(viewModel.urlError.value)
            assertEquals("http://127.0.0.1:11434/v1", dao.saved.single().baseUrl)
            assertEquals("sk-test", secrets.values.single())
        }

    private fun provider(baseUrl: String) =
        ProviderEntity(
            name = "本地",
            baseUrl = baseUrl,
            model = "test-model",
            createdAt = NOW,
        )

    private class FakeProviderDao : ProviderDao {
        val saved = mutableListOf<ProviderEntity>()

        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = saved.firstOrNull { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? = saved.firstOrNull { it.enabled }

        override suspend fun upsert(entity: ProviderEntity): Long {
            val id = if (entity.id == 0L) SAVED_ID else entity.id
            saved += entity.copy(id = id)
            return id
        }

        override suspend fun deleteById(id: Long) {
            saved.removeAll { it.id == id }
        }
    }

    private class FakeSecrets : SecretStore {
        val values = mutableListOf<String>()

        override fun put(
            key: String,
            value: String,
        ) {
            values += value
        }

        override fun get(key: String): String? = values.lastOrNull()

        override fun delete(key: String) = Unit
    }

    private companion object {
        const val NOW = 5L
        const val SAVED_ID = 3L
    }
}
