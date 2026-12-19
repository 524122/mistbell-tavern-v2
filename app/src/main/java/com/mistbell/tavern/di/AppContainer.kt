package com.mistbell.tavern.di

import android.content.Context
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.avatar.retainedPortraitKeys
import com.mistbell.tavern.data.backup.BackupRepository
import com.mistbell.tavern.data.backup.BackupTables
import com.mistbell.tavern.data.backup.RoomBackupExtraWriter
import com.mistbell.tavern.data.backup.RoomBackupStore
import com.mistbell.tavern.data.backup.RoomBackupWriter
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.RoomActionRecorder
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.StoryLauncher
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.KeystoreSecretStore
import com.mistbell.tavern.data.secure.SecretStore
import com.mistbell.tavern.host.TurnHost
import com.mistbell.tavern.host.TurnRunner
import com.mistbell.tavern.story.BuiltInStories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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

    val characterRepository: CharacterRepository by lazy {
        CharacterRepository(database.characterDao(), RoomTransactionRunner(database))
    }

    val worldBookRepository: WorldBookRepository by lazy {
        WorldBookRepository(database.worldBookDao())
    }

    val chatRepository: ChatRepository by lazy {
        // 消息和叶节点要一起提交。假 DAO 的单测用仓库缺省的直接执行。
        ChatRepository(
            database.conversationDao(),
            database.messageDao(),
            RoomTransactionRunner(database),
        )
    }

    val memoryRepository: MemoryRepository by lazy {
        MemoryRepository(database.memoryDao(), transactions = RoomTransactionRunner(database))
    }

    val playRepository: PlayRepository by lazy {
        val paths = ChatPlayPaths(database.conversationDao(), database.messageDao())
        PlayRepository(database.playDao(), paths, RoomTransactionRunner(database), BuiltInStories)
    }

    /** 宿主发起的示范故事入口：只有界面点「开始」才创建内置角色、会话与绑定。 */
    val storyLauncher: StoryLauncher by lazy {
        StoryLauncher(
            characters = characterRepository,
            chat = chatRepository,
            play = playRepository,
            settings = settingsRepository,
            transactions = RoomTransactionRunner(database),
        )
    }

    val bindingRepository: BindingRepository by lazy { BindingRepository(database.bindingDao()) }

    /** 备份与恢复：整库导出，以及合并或覆盖式恢复。 */
    val backupRepository: BackupRepository by lazy {
        val tables =
            BackupTables(
                characters = database.characterDao(),
                conversations = database.conversationDao(),
                messages = database.messageDao(),
                memories = database.memoryDao(),
                worldBooks = database.worldBookDao(),
                bindings = database.bindingDao(),
                play = database.playDao(),
                ledgers = database.ledgerDao(),
                settings = database.settingsDao(),
            )
        BackupRepository(
            store = RoomBackupStore(tables),
            writer = RoomBackupWriter(tables),
            extras = RoomBackupExtraWriter(tables),
            avatars = avatarStore,
            transactions = RoomTransactionRunner(database),
            awaitImportReady = ::awaitImportRecovery,
        )
    }

    val ledgerRepository: LedgerRepository by lazy { LedgerRepository(database.ledgerDao()) }

    /**
     * 抽取放在应用级协程里。
     *
     * 离开聊天页会取消界面上的收集，但不能把还没写完的事实一起取消。
     */
    val turnRunner: TurnRunner by lazy {
        TurnRunner(
            TurnHost(
                chat = chatRepository,
                providers = providerRepository,
                books = worldBookRepository,
                settings = settingsRepository,
                memories = memoryRepository,
                bindings = bindingRepository,
                ledgers = ledgerRepository,
                httpClient = httpClient,
                play = playRepository,
                actionLog = RoomActionRecorder(database.playDao()),
                transactions = RoomTransactionRunner(database),
            ),
            appScope,
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    private val importRecoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val importRecovery = CompletableDeferred<Unit>()
    private val importRecoveryStarted = AtomicBoolean(false)

    /**
     * 在 IO 上清掉上次导入中断留下的立绘。不挡首屏。
     *
     * 只跑一次。导入和导出通过 [awaitImportRecovery] 等它结束。
     * 导入要避免把还在写的暂存当成孤儿删掉。
     * 导出要等旧的 `{id}.png` 认领完，否则会把还没写上标识的立绘导成占位图。
     * 清理自己失败也不能把后面的导入和导出永远卡住，也不能把启动打崩。
     */
    fun startImportRecovery() {
        if (!importRecoveryStarted.compareAndSet(false, true)) return
        importRecoveryScope.launch {
            val failure = runCatching { recoverInterruptedImports() }.exceptionOrNull()
            importRecovery.complete(Unit)
            if (failure is CancellationException) throw failure
            if (failure is Error) throw failure
        }
    }

    /** 导入写暂存之前、导出读立绘之前调用。清理还没开始的话由这里补上。 */
    suspend fun awaitImportRecovery() {
        startImportRecovery()
        importRecovery.await()
    }

    /**
     * 进程在导入提交前被杀掉后，先把旧的 `{id}.png` 认领到立绘标识上，
     * 再删掉没有标识的立绘、暂存和临时文件。
     * 认领放在清扫前面：数字文件名不在标识集合里，先清扫会把已经导入成功的旧图删掉。
     */
    suspend fun recoverInterruptedImports() {
        val retained = retainedPortraitKeys(characterRepository, avatarStore)
        avatarStore.discardInterrupted(retained)
    }

    private companion object {
        const val CONNECT_TIMEOUT_SECONDS = 30L
        const val NO_TIMEOUT_MILLIS = 0L
        const val AVATAR_DIR = "avatars"
    }
}
