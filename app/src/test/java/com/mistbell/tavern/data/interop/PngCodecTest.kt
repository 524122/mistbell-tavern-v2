package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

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
    fun storesTextChunksAsBase64() {
        val bytes = PngCodec.write(listOf("chara" to FIRST), SEED)

        val bodies = rawTextBodies(bytes)

        assertEquals(listOf("chara"), bodies.keys.toList())
        val body = bodies.getValue("chara")
        assertTrue(BASE64.matches(body))
        assertEquals(FIRST, String(Base64.getDecoder().decode(body), Charsets.UTF_8))
    }

    @Test
    fun readsPlainTextChunksFromOlderBuilds() {
        val bytes = pngWithTextChunk("chara", FIRST)

        assertEquals(FIRST, PngCodec.readTextChunks(bytes)["chara"])
    }

    @Test
    fun ignoresBytesThatAreNotPng() {
        assertTrue(PngCodec.readTextChunks(byteArrayOf(1, 2, 3)).isEmpty())
    }

    @Test
    fun recognizesPngBySignature() {
        assertTrue(PngCodec.isPng(PngCodec.write(emptyList(), SEED)))
        assertFalse(PngCodec.isPng("{}".toByteArray()))
    }

    @Test
    fun rewriteKeepsImageAndOtherChunksAndReplacesCardChunks() {
        val original =
            pngWithRawChunks(
                listOf(
                    "IHDR" to headerChunk(512, 768),
                    "IDAT" to byteArrayOf(1, 2, 3, 4),
                    "tEXt" to textChunkData("Comment", "keep me"),
                    "tEXt" to textChunkData("chara", "old card"),
                    "iTXt" to textChunkData("ccv3", "old v3"),
                    "IEND" to ByteArray(0),
                ),
            )
        val chunks = listOf("chara" to FIRST, "ccv3" to SECOND)

        val bytes = requireNotNull(PngCodec.rewriteTextChunks(original, chunks, setOf("chara", "ccv3")))

        assertEquals(512 to 768, ihdrSize(bytes))
        assertEquals(listOf("IHDR", "tEXt", "tEXt", "IDAT", "tEXt", "IEND"), chunksOf(bytes).map { it.first })
        assertEquals(byteArrayOf(1, 2, 3, 4).toList(), chunksOf(bytes).first { it.first == "IDAT" }.second.toList())
        val bodies = rawTextBodies(bytes)
        assertEquals(listOf("chara", "ccv3", "Comment"), bodies.keys.toList())
        assertEquals("keep me", bodies.getValue("Comment"))
        assertEquals(FIRST, String(Base64.getDecoder().decode(bodies.getValue("chara")), Charsets.UTF_8))
        assertEquals(SECOND, String(Base64.getDecoder().decode(bodies.getValue("ccv3")), Charsets.UTF_8))
    }

    @Test
    fun rewriteReturnsNullWhenBytesAreNotPng() {
        assertNull(PngCodec.rewriteTextChunks(byteArrayOf(1, 2, 3), listOf("chara" to FIRST), setOf("chara")))
    }

    @Test
    fun rewriteReturnsNullWhenFirstChunkIsNotHeader() {
        val broken = pngWithRawChunks(listOf("IDAT" to byteArrayOf(1), "IEND" to ByteArray(0)))

        assertNull(PngCodec.rewriteTextChunks(broken, listOf("chara" to FIRST), setOf("chara")))
    }

    @Test
    fun rewriteReturnsNullWhenAChunkRunsPastTheEnd() {
        val original =
            pngWithRawChunks(
                listOf("IHDR" to headerChunk(64, 64), "IDAT" to byteArrayOf(1, 2, 3), "IEND" to ByteArray(0)),
            )
        val truncated = original.copyOfRange(0, original.size - TRUNCATED_BYTES)

        assertNull(PngCodec.rewriteTextChunks(truncated, listOf("chara" to FIRST), setOf("chara")))
    }

    private companion object {
        const val SEED = 7
        const val FIRST = "{\"first\":true}"
        const val SECOND = "{\"second\":true}"
        const val PNG_HEADER_BYTES = 8
        const val TRUNCATED_BYTES = 2
        val PNG_SIGNATURE = listOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val BASE64 = Regex("^[A-Za-z0-9+/]+={0,2}$")
    }
}
