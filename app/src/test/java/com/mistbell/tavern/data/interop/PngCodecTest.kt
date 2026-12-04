package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PNG 编解码的纯 JVM 回归：写出的块能被读回来，块序保持。
 */
class PngCodecTest {
    @Test
    fun writesAndReadsTextChunksInOrder() {
        val bytes = PngCodec.write(listOf("chara" to FIRST, "ccv3" to SECOND), SEED)

        val texts = PngCodec.readTextChunks(bytes)

        assertEquals(listOf("chara", "ccv3"), texts.keys.toList())
        assertEquals(FIRST, texts["chara"])
        assertEquals(SECOND, texts["ccv3"])
    }

    @Test
    fun producesPngSignature() {
        val bytes = PngCodec.write(listOf("chara" to FIRST), SEED)

        assertTrue(bytes.size > PNG_HEADER_BYTES)
        assertEquals(PNG_SIGNATURE, bytes.copyOfRange(0, PNG_SIGNATURE.size).toList())
    }

    @Test
    fun ignoresBytesThatAreNotPng() {
        assertTrue(PngCodec.readTextChunks(byteArrayOf(1, 2, 3)).isEmpty())
    }

    private companion object {
        const val SEED = 7
        const val FIRST = "{\"first\":true}"
        const val SECOND = "{\"second\":true}"
        const val PNG_HEADER_BYTES = 8
        val PNG_SIGNATURE = listOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    }
}
