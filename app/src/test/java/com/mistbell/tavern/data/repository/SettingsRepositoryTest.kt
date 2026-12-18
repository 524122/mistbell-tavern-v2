package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.entity.SettingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 用手写假 DAO 做纯 JVM 回归（旧仓库验证过的做法）：
 * 不需要 Android 运行时，也不需要 Robolectric。
 */
class SettingsRepositoryTest {
    private class FakeSettingsDao(initial: Map<String, String?> = emptyMap()) : SettingsDao {
        private val state = MutableStateFlow(initial)

        override suspend fun getValue(key: String): String? = state.value[key]

        override fun observeValue(key: String): Flow<String?> = MutableStateFlow(state.value[key])

        override suspend fun upsert(entity: SettingEntity) {
            state.value = state.value + (entity.key to entity.value)
        }

        override suspend fun deleteByKey(key: String) {
            state.value = state.value - key
        }

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    @Test
    fun returnsDefaultWhenKeyMissing() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao())

            assertEquals("fallback", repository.getString("missing", "fallback"))
            assertNull(repository.getString("missing"))
        }

    @Test
    fun readsBackWrittenValue() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao())

            repository.putString("ui_mode", "simple")

            assertEquals("simple", repository.getString("ui_mode"))
        }

    @Test
    fun observeFallsBackToDefault() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao())

            assertEquals("d", repository.observeString("missing", "d").first())
        }

    @Test
    fun userNameFallsBackToDefault() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao())

            assertEquals(SettingsRepository.DEFAULT_USER_NAME, repository.getUserName())
            assertEquals(SettingsRepository.DEFAULT_USER_NAME, repository.observeUserName().first())
        }

    @Test
    fun storesTrimmedUserNameAndClearsBlank() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao())

            repository.setUserName("  旅人  ")
            assertEquals("旅人", repository.getUserName())

            repository.setUserName("   ")
            assertEquals(SettingsRepository.DEFAULT_USER_NAME, repository.getUserName())
            assertNull(repository.getString(SettingsRepository.KEY_USER_NAME))
        }

    @Test
    fun removeRestoresDefault() =
        runTest {
            val repository = SettingsRepository(FakeSettingsDao(mapOf("k" to "v")))

            repository.remove("k")

            assertEquals("d", repository.getString("k", "d"))
        }
}
