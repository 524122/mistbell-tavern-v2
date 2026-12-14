package com.mistbell.tavern.extension

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 扩展沙箱的 spike 结论：契约先校验，Chicory 不进依赖。
 *
 * minSdk 26 低于官方 android-tests 要求的 API 33，这台工程没有做那次设备探针。
 */
class ExtensionGateTest {
    @Test
    fun spikeRefusesToLoadAPackage() {
        assertEquals("chicory-not-adopted", ExtensionGate.SPIKE)
        val error = runCatching { RejectedRuntime.load(ExtensionPackage("demo", "0")) }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertTrue(error?.message?.contains("API 33") == true)
    }

    @Test
    fun transformRejectsHistoryAndControlCharacters() {
        assertEquals("不改历史", ExtensionGate.check(request("transform", """{"scope":"history","text":"改掉"}""")))
        val control =
            ExtensionGate.check(
                request("transform", """{"scope":"user_input","text":"a\u0000b"}""", inputChars = 4),
            )

        assertEquals("含有控制字符", control)
    }

    @Test
    fun contributeRejectsAForeignSlot() {
        val body = """{"contributions":[{"slot":"HISTORY","text":"改历史"}]}"""

        assertEquals("席位不在白名单", ExtensionGate.check(request("contribute", body)))
    }

    @Test
    fun proposeFactsNeedARealMessage() {
        val missing = ExtensionGate.check(request("proposeFacts", """{"facts":[{"sourceMessageId":"9"}]}"""))
        val kept =
            ExtensionGate.check(
                request("proposeFacts", """{"facts":[{"sourceMessageId":"3"}]}""", ids = setOf(3)),
            )

        assertEquals("引用的消息不存在", missing)
        assertNull(kept)
    }

    @Test
    fun modelCallStaysWithTheHost() {
        assertEquals("扩展不能自己调模型", ExtensionGate.check(request("requestModelCall", "{}")))
    }

    private fun request(
        entry: String,
        body: String,
        inputChars: Int = 0,
        ids: Set<Long> = emptySet(),
    ): GateRequest {
        return GateRequest(
            entry = entry,
            response = Json.parseToJsonElement(body).jsonObject,
            inputChars = inputChars,
            messageIds = ids,
        )
    }
}
