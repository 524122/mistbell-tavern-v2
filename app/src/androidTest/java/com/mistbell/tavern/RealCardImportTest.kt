package com.mistbell.tavern

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.capability.MacroRenderer
import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.StCardCodec
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.interop.WorldBookJson
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.Migrations
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.MacroEngine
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
import com.mistbell.tavern.data.worldbook.WorldBookBudget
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 真实酒馆卡的导入验收：把一张从酒馆导出的真实卡（风见 幽香）推上设备，
 * 走应用自己的导入入口与聊天入口，看世界书在真实数据上的触发与注入。
 *
 * 为什么单独一个类：M2WorldBookEndToEndTest 用的是自造的小卡，字段都是挑过的；
 * 真实卡会带进自造卡想不到的形状——19 条全是常驻、全部 atDepth、内容远超预算、
 * 卡里还有没被识别的字段。这条链路只有拿真卡跑一遍才算验过。
 *
 * 原卡是第三方卡，不进仓库：跑之前先把它放到应用私有目录（见 [realCardFile] 的注释）。
 * 文件不在就整条用例跳过，不伪装成通过。
 */
@RunWith(AndroidJUnit4::class)
class RealCardImportTest {
    @Test
    fun realCardImportsAndInjectsItsConstantWorldBook() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val source = realCardFile(context)
            val original = requireNotNull(StCardCodec.read(source.readBytes())) { "原卡读不出来" }
            assertEquals(CARD_NAME, original.name)
            assertEquals(GREETING_COUNT, original.alternateGreetings.size)

            val rig = Rig(context)
            // 列表的 StateFlow 没有订阅者时上游不收集。awaitListed 看的就是这份列表。
            val listCollector = launch { rig.listViewModel.characters.collect { } }
            rig.listViewModel.importCard(context.contentResolver, Uri.fromFile(source))
            val character = awaitCharacter(rig.characterRepository, CARD_NAME)
            assertNull(rig.listViewModel.importError.value)
            val book = awaitWorldBook(rig.worldBookRepository, character.id)

            // 这张卡的世界书没有一条带关键词：19 条全是常驻，所以"关键词触发"在它身上不成立，
            // 能验的是常驻注入、预算截断与 atDepth 兜底。
            assertEquals(BOOK_NAME, book.name)
            assertEquals(ENTRY_COUNT, book.entries.size)
            assertTrue(book.entries.all { it.constant })
            assertTrue(book.entries.all { it.keys.isEmpty() })
            assertTrue(book.entries.all { it.positionNumeric == AT_DEPTH })
            // 原卡整张图被留下来：导出时才能只换卡数据、立绘原样带回去。
            assertArrayEquals(source.readBytes(), requireNotNull(rig.avatarStore.read(character.portraitKey)))

            val viewModel = rig.startChat(ProviderEntity.DEFAULT_CONTEXT_TOKENS)
            viewModel.load(character.id)
            val conversationId = awaitConversation(rig.chatRepository, character.id)

            val opening = openingMessages(original)
            val trace = sendAndTrace(rig, viewModel, conversationId, FIRST_INPUT, expectedMessages = 2 + opening)
            val bookSegments = trace.segments.filter { it.kind == SegmentKind.WORLD_BOOK }
            val injected = bookSegments.filter { it.injected }
            val dropped = bookSegments.filterNot { it.injected }

            // 19 条全是常驻：这一轮每条都被触发，溯源里只有"常驻"，没有一条是"命中：xxx"。
            assertEquals(ENTRY_COUNT, bookSegments.size)
            assertTrue(bookSegments.all { it.source.contains("常驻") })
            assertTrue(bookSegments.none { it.source.contains("命中：") })

            // 位置 4（atDepth）应用不支持：按"角色定义后"注入，并在溯源里标出来。
            val characterIndex = trace.segments.indexOfFirst { it.kind == SegmentKind.CHARACTER }
            val injectedIndices =
                trace.segments.mapIndexedNotNull { index, segment ->
                    index.takeIf { segment.kind == SegmentKind.WORLD_BOOK && segment.injected }
                }
            assertTrue(injectedIndices.isNotEmpty())
            assertTrue(injectedIndices.all { it > characterIndex })
            assertTrue(injected.all { it.label.contains(UNSUPPORTED_LABEL) })

            // 预算：默认 8192 上下文 → 2048 token，溢出即停。
            val budget = WorldBookBudget.budgetTokens(ProviderEntity.DEFAULT_CONTEXT_TOKENS, book)
            assertEquals(EXPECTED_BUDGET, budget)
            val used = injected.sumOf { it.tokens }
            assertTrue(used <= budget)
            assertEquals(1, dropped.count { it.label.endsWith(OVER_BUDGET_LABEL) })
            val stopped = dropped.filterNot { it.label.endsWith(OVER_BUDGET_LABEL) }
            assertTrue(stopped.all { it.label.endsWith(STOPPED_LABEL) })
            // 溢出点就是第一条被丢的条目：把它加回去就超预算。
            assertTrue(used + dropped.first().tokens > budget)
            // 没注入的条目排在注入序列之后，溯源面板上不会混进去。
            val firstDropped = trace.segments.indexOfFirst { !it.injected }
            assertTrue(firstDropped > trace.segments.indexOfLast { it.injected })

            // 模型真正看到的文本：注入的都在，被预算挤掉的都不在。
            val prompt = promptTextOf(rig.server.takeRequest().body.readUtf8())
            injected.forEach { assertTrue(prompt.contains(it.text)) }
            dropped.forEach { assertFalse(prompt.contains(it.text)) }

            // 常驻与输入无关：第二轮注入的条目与第一轮一模一样。
            val second = sendAndTrace(rig, viewModel, conversationId, SECOND_INPUT, expectedMessages = 4 + opening)
            val secondInjected = second.segments.filter { it.kind == SegmentKind.WORLD_BOOK && it.injected }
            assertEquals(injected.map { it.text }, secondInjected.map { it.text })

            // 导出：走应用自己的导出入口，卡字段与世界书都要在。
            awaitListed(rig.listViewModel, character.id)
            val exported = requireNotNull(rig.listViewModel.exportBytes(character.id))
            File(context.filesDir, EXPORT_FILE_NAME).writeBytes(exported)
            val reread = requireNotNull(StCardCodec.read(exported))
            assertEquals(CARD_NAME, reread.name)
            assertEquals(GREETING_COUNT, reread.alternateGreetings.size)
            assertEquals(original.description, reread.description)
            assertEquals(original.firstMessage, reread.firstMessage)
            // 卡里没被识别的字段（这张卡有 creator_notes / group_only_greetings）原样带出。
            assertEquals(original.extras?.keys, reread.extras?.keys)
            assertEquals(original.extensions, reread.extensions)
            val rereadEntries = requireNotNull(reread.characterBook)["entries"] as JsonArray
            assertEquals(ENTRY_COUNT, rereadEntries.size)
            // 表里那份规范化 JSON 同样是酒馆认的形状。
            val storedEntries = WorldBookJson.book(book)["entries"] as JsonArray
            assertEquals(ENTRY_COUNT, storedEntries.size)
            assertTrue(storedEntries.all { (it as JsonObject).containsKey("keys") })
            // 立绘带回来了：导出卡的图像尺寸与 IDAT 都和原卡一致，没被换成占位图。
            assertEquals(imageSizeOf(source.readBytes()), imageSizeOf(exported))
            assertEquals(idatLengthOf(source.readBytes()), idatLengthOf(exported))

            writeReport(context, REPORT_FILE_NAME, reportLines(original, source, book, trace, prompt, exported, reread))
            // 删除角色时立绘文件跟着删掉，不在应用目录里留垃圾。
            rig.listViewModel.delete(character.id)
            awaitAvatarGone(rig.avatarStore, character.portraitKey)
            listCollector.cancel()
            rig.server.shutdown()
        }

    @Test
    fun derivedCardTriggersOnKeywordAndRespectsBudget() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val source = realCardFile(context)
            val original = requireNotNull(StCardCodec.read(source.readBytes())) { "原卡读不出来" }
            val derived = withKeywords(original)
            val derivedFile =
                File(context.cacheDir, DERIVED_FILE_NAME).apply { writeBytes(StCardCodec.write(derived)) }

            val rig = Rig(context)
            rig.listViewModel.importCard(context.contentResolver, Uri.fromFile(derivedFile))
            val character = awaitCharacter(rig.characterRepository, CARD_NAME)
            assertNull(rig.listViewModel.importError.value)
            val book = awaitWorldBook(rig.worldBookRepository, character.id)
            assertEquals(ENTRY_COUNT, book.entries.size)
            assertEquals(2, book.entries.count { !it.constant })
            assertEquals(listOf(HIT_KEY), book.entries.single { it.uid == HIT_INDEX }.keys)
            assertEquals(listOf(MISS_KEY), book.entries.single { it.uid == MISS_INDEX }.keys)
            // 溯源里的 text 是渲染后的文本，按同一套宏上下文算出来才能逐条对上。
            val rendered = book.entries.associate { it.uid to renderedText(derived, it) }

            // 第一轮：大上下文，预算足够。关键词命中的那条进提示词，没命中的那条连溯源都不进。
            val viewModel = rig.startChat(LARGE_CONTEXT_TOKENS)
            viewModel.load(character.id)
            val conversationId = awaitConversation(rig.chatRepository, character.id)
            val opening = openingMessages(derived)
            val hit = sendAndTrace(rig, viewModel, conversationId, HIT_INPUT, expectedMessages = 2 + opening)
            val hitSegments = hit.segments.filter { it.kind == SegmentKind.WORLD_BOOK }
            assertEquals(ENTRY_COUNT - 1, hitSegments.size)
            assertTrue(hitSegments.all { it.injected })
            val hitSegment = hitSegments.single { it.text == rendered.getValue(HIT_INDEX) }
            assertTrue(hitSegment.source.contains("命中：" + HIT_KEY))
            assertTrue(hitSegments.filterNot { it === hitSegment }.all { it.source.contains("常驻") })
            assertTrue(hit.segments.none { it.text == rendered.getValue(MISS_INDEX) })
            val hitPrompt = promptTextOf(rig.server.takeRequest().body.readUtf8())
            assertTrue(hitPrompt.contains(hitSegment.text))
            assertFalse(hitPrompt.contains(rendered.getValue(MISS_INDEX)))

            // 第二轮：同一个词不在扫描窗口里，这条条目就不该出现——这才是"没命中"，
            // 与"命中了却被预算挤掉"在溯源上是两回事。
            val miss = sendAndTrace(rig, viewModel, conversationId, MISS_INPUT, expectedMessages = 4 + opening)
            assertEquals(ENTRY_COUNT - 2, miss.segments.count { it.kind == SegmentKind.WORLD_BOOK })
            assertTrue(miss.segments.none { it.text == rendered.getValue(HIT_INDEX) })
            assertTrue(miss.segments.none { it.text == rendered.getValue(MISS_INDEX) })

            // 第三轮：把上下文改回默认的 8192，预算又不够了。关键词照样命中，
            // 但常驻条目先把预算吃光，这条只能进溯源、不进提示词。
            rig.useContextTokens(ProviderEntity.DEFAULT_CONTEXT_TOKENS)
            val squeezed = sendAndTrace(rig, viewModel, conversationId, HIT_INPUT, expectedMessages = 6 + opening)
            val squeezedHit = squeezed.segments.single { it.text == rendered.getValue(HIT_INDEX) }
            assertFalse(squeezedHit.injected)
            assertTrue(squeezedHit.source.contains("命中：" + HIT_KEY))
            assertTrue(squeezedHit.label.endsWith(STOPPED_LABEL))
            assertTrue(squeezed.segments.any { it.kind == SegmentKind.WORLD_BOOK && it.injected })
            val squeezedPrompt = promptTextOf(rig.server.takeRequest().body.readUtf8())
            assertFalse(squeezedPrompt.contains(rendered.getValue(HIT_INDEX)))

            val lines =
                listOf(
                    "card=" + derived.name + "（派生卡：idx " + HIT_INDEX + " 键 " + HIT_KEY +
                        "，idx " + MISS_INDEX + " 键 " + MISS_KEY + "）",
                    "entries=" + book.entries.size,
                    "large_context_tokens=" + LARGE_CONTEXT_TOKENS,
                    "large_budget_tokens=" + WorldBookBudget.budgetTokens(LARGE_CONTEXT_TOKENS, book),
                    "turn1_segments=" + hitSegments.size,
                    "turn1_hit_source=" + hitSegment.source,
                    "turn1_hit_tokens=" + hitSegment.tokens,
                    "turn2_segments=" + miss.segments.count { it.kind == SegmentKind.WORLD_BOOK },
                    "turn3_context_tokens=" + ProviderEntity.DEFAULT_CONTEXT_TOKENS,
                    "turn3_budget_tokens=" + WorldBookBudget.budgetTokens(ProviderEntity.DEFAULT_CONTEXT_TOKENS, book),
                    "turn3_hit_injected=" + squeezedHit.injected,
                    "turn3_hit_label=" + squeezedHit.label,
                    "turn3_injected=" + squeezed.segments.count { it.kind == SegmentKind.WORLD_BOOK && it.injected },
                    "turn3_dropped=" + squeezed.segments.count { it.kind == SegmentKind.WORLD_BOOK && !it.injected },
                )
            writeReport(context, DERIVED_REPORT_FILE_NAME, lines)
            rig.server.shutdown()
        }

    /**
     * 在原卡的世界书上做两处改动，导出一张派生卡：给两条条目加上关键词并关掉常驻。
     *
     * 原卡 19 条全是常驻、没有一条带关键词，关键词触发在它身上无从验起；
     * 派生卡只改这两条，其余条目与原卡一字不差，用来在真实内容上验关键词触发。
     */
    private fun withKeywords(card: CharacterCard): CharacterCard {
        val book = requireNotNull(card.characterBook) { "原卡没有世界书" }
        val entries = (book["entries"] as JsonArray).map { it as JsonObject }
        val patched =
            entries.mapIndexed { index, entry ->
                when (index) {
                    HIT_INDEX -> withKeys(entry, HIT_KEY)
                    MISS_INDEX -> withKeys(entry, MISS_KEY)
                    else -> entry
                }
            }
        return card.copy(characterBook = JsonObject(book + mapOf("entries" to JsonArray(patched))))
    }

    private fun withKeys(
        entry: JsonObject,
        key: String,
    ): JsonObject {
        val changes =
            mapOf<String, JsonElement>(
                "constant" to JsonPrimitive(false),
                "keys" to JsonArray(listOf(JsonPrimitive(key))),
            )
        return JsonObject(entry + changes)
    }

    /** 条目渲染后的文本：与聊天页装配时用同一套宏上下文，溯源里的 text 才能对上。 */
    private fun renderedText(
        card: CharacterCard,
        entry: WorldBookEntry,
    ): String {
        val macros = MacroContext.of(card, SettingsRepository.DEFAULT_USER_NAME)
        return MacroEngine.render(entry.content, macros).text
    }

    /**
     * 原卡要事先放到应用私有目录（第三方卡不进仓库）：
     * adb push 1.png /data/local/tmp/real-card.png
     * adb shell run-as com.mistbell.tavern cp /data/local/tmp/real-card.png files/real-card.png
     * 文件不在就跳过整条用例，不伪装成通过。
     */
    private fun realCardFile(context: Context): File {
        val file = File(context.filesDir, CARD_FILE_NAME)
        assumeTrue("先把原卡放到 " + file.absolutePath, file.isFile)
        return file
    }

    /**
     * load 会把非空开场白先写成一条角色消息。等待条数要算上它，
     * 否则用户消息一落库就达到旧的条数，助手回复还没写完就去读溯源。
     */
    private fun openingMessages(card: CharacterCard): Int {
        val macros = MacroContext.of(card, SettingsRepository.DEFAULT_USER_NAME)
        val text = MacroRenderer.render(card.firstMessage, macros).trim()
        return if (text.isEmpty()) 0 else 1
    }

    /** 发一轮：假服务器先排好回复，再走聊天页自己的发送入口，等这一轮的溯源落库。 */
    private suspend fun sendAndTrace(
        rig: Rig,
        viewModel: ChatViewModel,
        conversationId: Long,
        input: String,
        expectedMessages: Int,
    ): InjectionTrace {
        awaitReady(viewModel)
        rig.server.enqueue(sseReply(REPLY_TEXT))
        viewModel.onInputChange(input)
        viewModel.send()
        return awaitTrace(viewModel, rig.chatRepository, conversationId, expectedMessages)
    }

    /**
     * 请求体里模型真正看到的文本：把消息内容拼起来。
     *
     * 不能直接对原始请求体做 contains：条目里有换行与引号，JSON 转义之后字面量就对不上了。
     */
    private fun promptTextOf(body: String): String {
        val messages = (Json.parseToJsonElement(body) as JsonObject)["messages"] as JsonArray
        return messages.joinToString("\n") { message ->
            ((message as JsonObject)["content"] as JsonPrimitive).content
        }
    }

    private fun reportLines(
        card: CharacterCard,
        source: File,
        book: WorldBook,
        trace: InjectionTrace,
        prompt: String,
        exported: ByteArray,
        reread: CharacterCard,
    ): List<String> {
        val bookSegments = trace.segments.filter { it.kind == SegmentKind.WORLD_BOOK }
        val injected = bookSegments.filter { it.injected }
        val dropped = bookSegments.filterNot { it.injected }
        val indexOfText = book.entries.associate { renderedText(card, it) to it.uid }
        val lines =
            mutableListOf(
                "card=" + card.name,
                "card_png_bytes=" + source.length(),
                "entries=" + book.entries.size,
                "all_constant=" + book.entries.all { it.constant },
                "all_keys_empty=" + book.entries.all { it.keys.isEmpty() },
                "position_numeric=" + book.entries.map { it.positionNumeric }.distinct(),
                "context_tokens=" + ProviderEntity.DEFAULT_CONTEXT_TOKENS,
                "budget_tokens=" + WorldBookBudget.budgetTokens(ProviderEntity.DEFAULT_CONTEXT_TOKENS, book),
                "used_tokens=" + injected.sumOf { it.tokens },
                "injected=" + injected.size,
                "dropped=" + dropped.size,
                "trace_segments=" + trace.segments.size,
                "trace_total_tokens=" + trace.totalTokens(),
                "prompt_chars=" + prompt.length,
            )
        bookSegments.forEach { segment ->
            val uid = indexOfText[segment.text]
            val comment = book.entries.firstOrNull { it.uid == uid }?.comment ?: "?"
            val state = if (segment.injected) "INJECTED" else "DROPPED"
            lines += state + " uid=" + uid + " tokens=" + segment.tokens + " comment=" + comment
            lines += "  label=" + segment.label
            lines += "  source=" + segment.source
        }
        lines += "export_bytes=" + exported.size
        lines += "export_entries=" + ((reread.characterBook?.get("entries") as JsonArray).size)
        lines += "export_greetings=" + reread.alternateGreetings.size
        return lines
    }

    private fun writeReport(
        context: Context,
        name: String,
        lines: List<String>,
    ) {
        File(context.filesDir, name).writeText(lines.joinToString("\n"))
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

    /** 删除是异步的（viewModelScope）：等到立绘文件真的没了。 */
    private suspend fun awaitAvatarGone(
        store: AvatarStore,
        portraitKey: String?,
    ) {
        withTimeout(WAIT_MILLIS) {
            while (store.read(portraitKey) != null) {
                delay(POLL_MILLIS)
            }
        }
    }

    private fun sseReply(text: String): MockResponse =
        MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"" + text + "\"}}]}\n\ndata: [DONE]\n\n")

    private companion object {
        const val CARD_NAME = "风见 幽香"
        const val BOOK_NAME = "风见 幽香（温柔）"
        const val CARD_FILE_NAME = "real-card.png"
        const val DERIVED_FILE_NAME = "real-card-derived.png"
        const val EXPORT_FILE_NAME = "real-card-export.png"
        const val REPORT_FILE_NAME = "real-card-report.txt"
        const val DERIVED_REPORT_FILE_NAME = "real-card-derived-report.txt"
        const val ENTRY_COUNT = 19
        const val GREETING_COUNT = 5
        const val AT_DEPTH = 4
        const val EXPECTED_BUDGET = 2048
        const val LARGE_CONTEXT_TOKENS = 200_000
        const val HIT_INDEX = 10
        const val MISS_INDEX = 6
        const val HIT_KEY = "大妖精"
        const val MISS_KEY = "琪露诺"
        const val FIRST_INPUT = "你好，今天花田里有什么？"
        const val SECOND_INPUT = "再说点什么"
        const val HIT_INPUT = "我想知道大妖精的能力"
        const val MISS_INPUT = "今天天气不错"
        const val REPLY_TEXT = "嗯。"
        const val UNSUPPORTED_LABEL = "原位置 4 暂不支持"
        const val OVER_BUDGET_LABEL = "超预算未注入"
        const val STOPPED_LABEL = "排在超预算条目之后未注入"
        const val WAIT_MILLIS = 10_000L
        const val POLL_MILLIS = 50L
        const val PNG_SIGNATURE_BYTES = 8
        const val CHUNK_HEADER_BYTES = 8
        const val INT_BYTES = 4
        const val SHIFT_8 = 8
        const val BYTE_MASK = 0xFF
        const val NOT_FOUND = -1
    }
}

/**
 * 一次用例要用的依赖：内存库 + 仓库 + 列表页 ViewModel + 假模型服务器。
 *
 * 库用内存的：这条链路只验导入与装配，不想在设备上留下角色数据；
 * 导入与聊天走的仍是应用自己的入口（CharacterListViewModel.importCard、ChatViewModel.send）。
 */
private class Rig(context: Context) {
    private val database =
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
    val avatarStore = AvatarStore(File(context.filesDir, "real-card-avatars"))
    val listViewModel = CharacterListViewModel(characterRepository, worldBookRepository, avatarStore)
    val server = MockWebServer()

    private var providerId = 0L

    /** 起假服务器、存一个提供商（密钥走 Keystore），返回聊天页 ViewModel。 */
    suspend fun startChat(contextTokens: Int): ChatViewModel {
        server.start()
        providerId =
            providerRepository.save(
                ProviderEntity(
                    name = "本地假服务器",
                    baseUrl = server.url("/v1").toString(),
                    model = "test-model",
                    createdAt = 0L,
                    contextTokens = contextTokens,
                ),
            )
        providerRepository.putApiKey(providerId, "sk-test")
        return ChatViewModel(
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
    }

    /** 改同一个提供商的上下文长度：世界书预算跟着变，端点与密钥不动。 */
    suspend fun useContextTokens(contextTokens: Int) {
        val current = requireNotNull(providerRepository.get(providerId))
        providerRepository.save(current.copy(contextTokens = contextTokens))
    }
}
