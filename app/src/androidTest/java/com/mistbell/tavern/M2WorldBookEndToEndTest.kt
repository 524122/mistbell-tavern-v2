package com.mistbell.tavern

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookJson
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.Migrations
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.PromptSegment
import com.mistbell.tavern.data.prompt.SegmentKind
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.KeystoreSecretStore
import com.mistbell.tavern.host.TurnHost
import com.mistbell.tavern.host.TurnRunner
import com.mistbell.tavern.ui.character.CharacterListViewModel
import com.mistbell.tavern.ui.chat.ChatViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M2 的验收链路：导入一张带世界书的酒馆卡 → 关键词触发并注入 → 导出卡。
 *
 * 走的是应用里真实的导入与聊天入口（CharacterListViewModel.importCard、ChatViewModel.send），
 * 只把模型端点换成设备上的假服务器：不打真实 API，也不需要真密钥。
 * 导出的 PNG 落到应用私有目录，测试跑完可以用 adb 取出来给酒馆读回。
 */
@RunWith(AndroidJUnit4::class)
class M2WorldBookEndToEndTest {
    @Test
    fun importedWorldBookTriggersOnKeywordAndExportsReadableCard() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database =
                Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                    .addMigrations(
                        Migrations.MIGRATION_1_2,
                        Migrations.MIGRATION_2_3,
                        Migrations.MIGRATION_3_4,
                        Migrations.MIGRATION_4_5,
                    )
                    .build()
            val characterRepository = CharacterRepository(database.characterDao())
            val worldBookRepository = WorldBookRepository(database.worldBookDao())
            val chatRepository = ChatRepository(database.conversationDao(), database.messageDao())
            val settingsRepository = SettingsRepository(database.settingsDao())
            val providerRepository = ProviderRepository(database.providerDao(), KeystoreSecretStore(context))

            // 导入：先把卡写成 PNG 文件，再走应用自己的导入入口。
            val source = File(context.cacheDir, IMPORT_FILE_NAME).apply { writeBytes(StCardCodec.write(card())) }
            val listViewModel =
                CharacterListViewModel(
                    characterRepository,
                    worldBookRepository,
                    AvatarStore(File(context.filesDir, "m2-avatars")),
                )
            // 列表的 StateFlow 没有订阅者时上游不收集。awaitListed 看的就是这份列表。
            val listCollector = launch { listViewModel.characters.collect { } }
            listViewModel.importCard(context.contentResolver, Uri.fromFile(source))
            val character = awaitCharacter(characterRepository, CARD_NAME)
            val book = awaitWorldBook(worldBookRepository, character.id)
            assertEquals(3, book.entries.size)

            // 聊天：假服务器当模型端点，密钥照应用里的路径走 Keystore。
            val server = MockWebServer()
            server.start()
            val providerId =
                providerRepository.save(
                    ProviderEntity(
                        name = "本地假服务器",
                        baseUrl = server.url("/v1").toString(),
                        model = "test-model",
                        createdAt = 0L,
                    ),
                )
            providerRepository.putApiKey(providerId, "sk-test")
            val chatViewModel =
                ChatViewModel(
                    characterRepository,
                    TurnRunner(
                        TurnHost(
                            chat = chatRepository,
                            providers = providerRepository,
                            books = worldBookRepository,
                            settings = settingsRepository,
                            memories =
                                MemoryRepository(
                                    database.memoryDao(),
                                    transactions = RoomTransactionRunner(database),
                                ),
                            bindings = BindingRepository(database.bindingDao()),
                            ledgers = LedgerRepository(database.ledgerDao()),
                            httpClient = OkHttpClient(),
                        ),
                    ),
                )
            chatViewModel.load(character.id)
            val conversationId = awaitConversation(chatRepository, character.id)
            awaitReady(chatViewModel)

            // 第一轮：输入同时带主键与次键，那条要被带进来；常驻条目也在。
            // 开场白已经是第一句，里面有「躲雨」，所以「雨」从这一轮就命中。
            server.enqueue(sseReply("在的。"))
            chatViewModel.onInputChange("我想知道书店的规矩")
            chatViewModel.send()
            val firstTrace =
                awaitTrace(
                    viewModel = chatViewModel,
                    repository = chatRepository,
                    conversationId = conversationId,
                    expectedMessages = 3,
                )
            val firstBook = bookSegmentsOf(firstTrace)
            assertTrue(firstBook.any { it.injected && it.source.contains("命中：书店") && it.text == SHOP_ENTRY })
            assertTrue(firstBook.any { it.injected && it.source.contains("常驻") && it.text == CONSTANT_ENTRY })
            assertTrue(firstBook.any { it.injected && it.source.contains("命中：雨") && it.text == RAIN_ENTRY })
            assertTrue(server.takeRequest().body.readUtf8().contains(SHOP_ENTRY))

            // 第二轮：换成"雨"。atDepth 位置应用不支持，要按"角色定义后"注入并在溯源里标出来。
            server.enqueue(sseReply("嗯。"))
            chatViewModel.onInputChange("外面下雨了")
            chatViewModel.send()
            val secondTrace =
                awaitTrace(
                    viewModel = chatViewModel,
                    repository = chatRepository,
                    conversationId = conversationId,
                    expectedMessages = 5,
                )
            val rain = secondTrace.segments.single { it.text == RAIN_ENTRY }
            assertTrue(rain.injected)
            assertTrue(rain.label.contains("原位置 4 暂不支持"))
            assertTrue(server.takeRequest().body.readUtf8().contains(RAIN_ENTRY))

            // 导出：走应用自己的导出入口。读回来世界书还在，形状是酒馆认的规范字段。
            awaitListed(listViewModel, character.id)
            val exported = requireNotNull(listViewModel.exportBytes(character.id))
            File(context.filesDir, EXPORT_FILE_NAME).writeBytes(exported)
            val reread = requireNotNull(StCardCodec.read(exported))
            val exportedEntries = requireNotNull(reread.characterBook)["entries"] as JsonArray
            assertEquals(3, exportedEntries.size)
            val shop = exportedEntries.map { it as JsonObject }.single { commentOf(it) == "书店的规矩" }
            assertTrue(shop.containsKey("keys") && shop.containsKey("secondary_keys") && shop.containsKey("enabled"))
            assertEquals("after_char", (shop["position"] as JsonPrimitive).content)
            val extensions = shop["extensions"] as JsonObject
            assertEquals("1", (extensions["position"] as JsonPrimitive).content)
            assertEquals("100", (extensions["probability"] as JsonPrimitive).content)

            // 表里那份规范化 JSON 同样是酒馆认的形状：entries 是数组，键名是规范名。
            val stored = WorldBookJson.book(book)
            assertTrue(stored["entries"] is JsonArray)
            assertTrue((stored["entries"] as JsonArray).all { (it as JsonObject).containsKey("keys") })

            listCollector.cancel()
            server.shutdown()
        }

    /** 导入是异步的（viewModelScope）：等到角色真的落库。 */
    private suspend fun awaitCharacter(
        repository: CharacterRepository,
        name: String,
    ): CharacterEntity =
        withTimeout(WAIT_MILLIS) {
            var found = repository.findByName(name)
            while (found == null) {
                delay(POLL_MILLIS)
                found = repository.findByName(name)
            }
            found
        }

    /** 导入是一条协程：角色先落库，世界书随后才物化进表，所以要等到表里真的有这本书。 */
    private suspend fun awaitWorldBook(
        repository: WorldBookRepository,
        characterId: Long,
    ): WorldBook =
        withTimeout(WAIT_MILLIS) {
            var book = repository.getForCharacter(characterId)
            while (book == null) {
                delay(POLL_MILLIS)
                book = repository.getForCharacter(characterId)
            }
            book
        }

    /** ChatViewModel.load 会先建会话行。发送还要再等 [awaitReady]，开场白写完才能发。 */
    private suspend fun awaitConversation(
        repository: ChatRepository,
        characterId: Long,
    ): Long =
        withTimeout(WAIT_MILLIS) {
            var id = repository.observeConversations(characterId).first().firstOrNull()?.id
            while (id == null) {
                delay(POLL_MILLIS)
                id = repository.observeConversations(characterId).first().firstOrNull()?.id
            }
            id
        }

    /** 会话行先落库，开场白还在写。等到可以发，再发，避免抢在开场白前面。 */
    private suspend fun awaitReady(viewModel: ChatViewModel) {
        withTimeout(WAIT_MILLIS) {
            while (!viewModel.state.value.ready) {
                delay(POLL_MILLIS)
            }
        }
    }

    /** 列表要有订阅者才收集。等到这张卡出现在列表里。 */
    private suspend fun awaitListed(
        viewModel: CharacterListViewModel,
        characterId: Long,
    ) {
        withTimeout(WAIT_MILLIS) {
            while (viewModel.characters.value.none { it.id == characterId }) {
                delay(POLL_MILLIS)
            }
        }
    }

    /** 等这一轮的助手消息落库，再把它的溯源读出来；聊天报错就直接失败，不干等超时。 */
    private suspend fun awaitTrace(
        viewModel: ChatViewModel,
        repository: ChatRepository,
        conversationId: Long,
        expectedMessages: Int,
    ): InjectionTrace =
        withTimeout(WAIT_MILLIS) {
            var messages = repository.listMessages(conversationId)
            while (messages.size < expectedMessages) {
                val snapshot = viewModel.state.value
                // 开场白还在写时，抢发会被记成「还没准备好」。准备好之后那条会清掉，不能当成这轮失败。
                if (snapshot.ready) {
                    check(snapshot.error == null) { "聊天失败：" + snapshot.error }
                }
                delay(POLL_MILLIS)
                messages = repository.listMessages(conversationId)
            }
            requireNotNull(InjectionTrace.fromJson(requireNotNull(messages.last().traceJson)))
        }

    private fun bookSegmentsOf(trace: InjectionTrace): List<PromptSegment> {
        return trace.segments.filter { it.kind == SegmentKind.WORLD_BOOK }
    }

    private fun commentOf(entry: JsonObject): String? = (entry["comment"] as? JsonPrimitive)?.content

    private fun card(): CharacterCard =
        CharacterCard(
            name = CARD_NAME,
            description = "旧书店的店员。",
            firstMessage = "「要买书，还是躲雨？」",
            characterBook = Json.parseToJsonElement(BOOK_JSON) as JsonObject,
        )

    private fun sseReply(text: String): MockResponse =
        MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"" + text + "\"}}]}\n\ndata: [DONE]\n\n")

    private companion object {
        const val CARD_NAME = "林岚"
        const val SHOP_ENTRY = "旧书店只在深夜开门，货架第三排放着不卖的书。"
        const val CONSTANT_ENTRY = "林岚说话总是很慢。"
        const val RAIN_ENTRY = "雨夜的路灯会坏。"
        const val IMPORT_FILE_NAME = "m2-worldbook-import.png"
        const val EXPORT_FILE_NAME = "m2-worldbook-export.png"
        const val WAIT_MILLIS = 10_000L
        const val POLL_MILLIS = 50L

        /**
         * 卡内嵌世界书，按酒馆规范字段写：entries 是数组，position 是字符串，数字位置在 extensions 里。
         * 三条条目各管一件事：主键加次键门控、常驻、atDepth 位置（应用不支持，要能看到兜底标注）。
         */
        val BOOK_JSON =
            """
            {
              "name": "旧书店设定",
              "description": "M2 设备侧验收",
              "scan_depth": 3,
              "entries": [
                {
                  "uid": 11,
                  "comment": "书店的规矩",
                  "content": "旧书店只在深夜开门，货架第三排放着不卖的书。",
                  "keys": ["书店", "旧书"],
                  "secondary_keys": ["规矩"],
                  "enabled": true,
                  "constant": false,
                  "insertion_order": 100,
                  "position": "after_char",
                  "selective": true,
                  "selectiveLogic": 0,
                  "useProbability": true,
                  "extensions": { "position": 1, "probability": 100 }
                },
                {
                  "uid": 12,
                  "comment": "常驻条目",
                  "content": "林岚说话总是很慢。",
                  "keys": [],
                  "enabled": true,
                  "constant": true,
                  "insertion_order": 50,
                  "position": "before_char",
                  "selective": false,
                  "selectiveLogic": 0,
                  "useProbability": true,
                  "extensions": { "position": 0, "probability": 100 }
                },
                {
                  "uid": 13,
                  "comment": "雨夜的路灯",
                  "content": "雨夜的路灯会坏。",
                  "keys": ["雨"],
                  "enabled": true,
                  "constant": false,
                  "insertion_order": 200,
                  "position": "after_char",
                  "selective": false,
                  "selectiveLogic": 0,
                  "useProbability": true,
                  "extensions": { "position": 4, "probability": 100, "depth": 2, "role": "system" }
                }
              ]
            }
            """.trimIndent()
    }
}
