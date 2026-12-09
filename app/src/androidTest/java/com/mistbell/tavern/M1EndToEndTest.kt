package com.mistbell.tavern

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.Migrations
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.prompt.SegmentKind
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import com.mistbell.tavern.network.LlmRequest
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M1 的验收链路：导入一张酒馆卡 → 存库 → 装配提示词 → 流式拿到回复 → 落库带溯源。
 *
 * 模型端点用本地假服务器，不打真实 API、不需要密钥。
 */
@RunWith(AndroidJUnit4::class)
class M1EndToEndTest {
    @Test
    fun importedCardStreamsReplyAndKeepsTrace() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database =
                Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                    .addMigrations(Migrations.MIGRATION_1_2)
                    .build()
            val characterRepository = CharacterRepository(database.characterDao())
            val chatRepository = ChatRepository(database.conversationDao(), database.messageDao())

            val card =
                CharacterCard(
                    name = "林岚",
                    description = "旧书店的店员。",
                    firstMessage = "「要买书，还是躲雨？」",
                )
            val pngBytes = StCardCodec.write(card)

            val imported = StCardCodec.read(pngBytes)
            assertNotNull(imported)
            val characterId =
                characterRepository.save(
                    CharacterEntity(
                        name = imported?.name.orEmpty(),
                        cardJson = CardJson.canonical(imported ?: card),
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                )

            val stored = characterRepository.get(characterId)
            assertNotNull(stored)
            val storedCard = CardParser.parse(stored?.cardJson.orEmpty())
            assertNotNull(storedCard)
            val assembly =
                PromptBuilder.build(
                    PromptRequest(
                        card = storedCard ?: card,
                        history = emptyList(),
                        userInput = "在吗",
                        macros = MacroContext.of(storedCard ?: card, "旅人"),
                    ),
                )

            val server = MockWebServer()
            server.start()
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(SSE_BODY),
            )
            val client = LlmClient(OkHttpClient(), server.url("/v1").toString(), "test-model", "sk-test")
            val request = LlmRequest(assembly.messages.map { LlmMessage(it.role, it.content) })

            val chunks = client.stream(request).toList()
            val reply = chunks.filterNot { it.done }.joinToString("") { it.content }

            assertEquals("在。", reply)
            assertTrue(assembly.trace.segments.any { it.kind == SegmentKind.USER })

            val conversationId = chatRepository.createConversation(characterId, "测试")
            chatRepository.appendMessage(conversationId, MessageRole.ASSISTANT, reply, assembly.trace.toJson())
            val messages = chatRepository.listMessages(conversationId)
            assertEquals(1, messages.size)
            assertNotNull(messages.first().traceJson)

            server.shutdown()
            database.close()
        }

    private companion object {
        const val SSE_BODY =
            "data: {\"choices\":[{\"delta\":{\"content\":\"在。\"}}]}\n\ndata: [DONE]\n\n"
    }
}
