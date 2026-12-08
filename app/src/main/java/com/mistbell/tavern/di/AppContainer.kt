package com.mistbell.tavern.di

import android.content.Context
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.KeystoreSecretStore
import com.mistbell.tavern.data.secure.SecretStore
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 手工依赖注入容器（不引 Hilt）。
 *
 * 约定：容器只在 Application、Activity 与 ViewModel 工厂里取用；
 * 业务代码只依赖构造参数，不回头找容器。
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    /** 立绘放应用私有目录里的文件，不进库（见 AvatarStore 的说明）。 */
    val avatarStore: AvatarStore by lazy { AvatarStore(File(appContext.filesDir, AVATAR_DIR)) }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(database.settingsDao()) }

    val characterRepository: CharacterRepository by lazy { CharacterRepository(database.characterDao()) }

    val worldBookRepository: WorldBookRepository by lazy {
        WorldBookRepository(database.worldBookDao())
    }

    val chatRepository: ChatRepository by lazy {
        ChatRepository(database.conversationDao(), database.messageDao())
    }

    val secretStore: SecretStore by lazy { KeystoreSecretStore(appContext) }

    val providerRepository: ProviderRepository by lazy {
        ProviderRepository(database.providerDao(), secretStore)
    }

    /**
     * 模型请求用的 HTTP 客户端。
     *
     * 读超时设成 0（不超时）：流式对话的连接会长时间挂着，
     * 用默认读超时会把正常的慢回复掐断。
     */
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(NO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            .build()
    }

    private companion object {
        const val CONNECT_TIMEOUT_SECONDS = 30L
        const val NO_TIMEOUT_MILLIS = 0L
        const val AVATAR_DIR = "avatars"
    }
}
