package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 原图换文本块的失败路径：截断和损坏的长度都要退回占位图，不能写出一张没图像的卡。
 */
class PngRewriteTest {
    @Test
    fun returnsNullWhenTheFileEndsBeforeImageData() {
        val original =
            pngWithRawChunks(
                listOf(
                    "IHDR" to headerChunk(512, 768),
                    "tEXt" to textChunkData("chara", "not-base64!"),
                ),
            )

        assertEquals("not-base64!", PngCodec.readTextChunks(original)["chara"])
        assertNull(PngCodec.rewriteTextChunks(original, listOf("chara" to CARD_JSON), setOf("chara")))
    }

    @Test
    fun returnsNullWhenTheFileEndsBeforeIend() {
        val original =
            pngWithRawChunks(
                listOf(
                    "IHDR" to headerChunk(512, 768),
                    "IDAT" to byteArrayOf(1, 2, 3, 4),
                ),
            )

        assertNull(PngCodec.rewriteTextChunks(original, listOf("chara" to CARD_JSON), setOf("chara")))
    }

    @Test
    fun returnsNullWhenChunkLengthWouldOverflow() {
        val original =
            withChunkHeader(
                pngWithRawChunks(
                    listOf("IHDR" to headerChunk(64, 64), "tEXt" to textChunkData("chara", "not-base64!")),
                ),
                Int.MAX_VALUE,
                "IDAT",
            )

        assertEquals("not-base64!", PngCodec.readTextChunks(original)["chara"])
        assertNull(PngCodec.rewriteTextChunks(original, listOf("chara" to CARD_JSON), setOf("chara")))
    }

    @Test
    fun cardExportUsesPlaceholderWhenTheImageHasNoPixels() {
        val image =
            pngWithRawChunks(
                listOf(
                    "IHDR" to headerChunk(512, 768),
                    "tEXt" to textChunkData(StCardCodec.CHUNK_V2, "old card"),
                ),
            )

        val bytes = StCardCodec.write(CharacterCard(name = "林岚"), image)

        assertEquals(PLACEHOLDER_SIZE to PLACEHOLDER_SIZE, ihdrSize(bytes))
        assertEquals("林岚", StCardCodec.read(bytes)?.name)
    }

    private companion object {
        const val CARD_JSON = "{\"name\":\"林岚\"}"
        const val PLACEHOLDER_SIZE = 64
    }
}
