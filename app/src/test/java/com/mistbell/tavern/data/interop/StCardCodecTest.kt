package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/**
 * 角色卡读写闭环：写进去再读出来，字段不能丢。
 */
class StCardCodecTest {
    @Test
    fun roundTripsCardThroughPng() {
        val card = sampleCard()

        val restored = StCardCodec.read(StCardCodec.write(card))

        assertNotNull(restored)
        assertEquals(card.name, restored?.name)
        assertEquals(card.description, restored?.description)
        assertEquals(card.firstMessage, restored?.firstMessage)
        assertEquals(card.alternateGreetings, restored?.alternateGreetings)
        assertEquals(card.tags, restored?.tags)
    }

    @Test
    fun writesV2ChunkBeforeV3Chunk() {
        val bytes = StCardCodec.write(sampleCard())

        val keys = PngCodec.readTextChunks(bytes).keys.toList()

        assertEquals(listOf(StCardCodec.CHUNK_V2, StCardCodec.CHUNK_V3), keys)
    }

    @Test
    fun prefersV3ChunkWhenBothExist() {
        val v2 = CardJson.buildV2(sampleCard().copy(name = "旧名"))
        val v3 = CardJson.buildV3(sampleCard().copy(name = "新名"))
        val chunks = listOf(StCardCodec.CHUNK_V2 to v2, StCardCodec.CHUNK_V3 to v3)

        val bytes = PngCodec.write(chunks, SEED)

        assertEquals("新名", StCardCodec.read(bytes)?.name)
    }

    @Test
    fun fallsBackToV2ChunkWhenV3Missing() {
        val bytes = PngCodec.write(listOf(StCardCodec.CHUNK_V2 to CardJson.buildV2(sampleCard())), SEED)

        assertEquals("林岚", StCardCodec.read(bytes)?.name)
    }

    @Test
    fun returnsNullForImageWithoutCardChunks() {
        assertNull(StCardCodec.read(PngCodec.write(emptyList(), SEED)))
    }

    @Test
    fun writesCardDataAsBase64InTextChunks() {
        val bytes = StCardCodec.write(sampleCard())

        val bodies = rawTextBodies(bytes)

        assertEquals(listOf(StCardCodec.CHUNK_V2, StCardCodec.CHUNK_V3), bodies.keys.toList())
        val v2 = String(Base64.getDecoder().decode(bodies.getValue(StCardCodec.CHUNK_V2)), Charsets.UTF_8)
        val v3 = String(Base64.getDecoder().decode(bodies.getValue(StCardCodec.CHUNK_V3)), Charsets.UTF_8)
        assertEquals(CardJson.buildV2(sampleCard()), v2)
        assertEquals(CardJson.buildV3(sampleCard()), v3)
    }

    @Test
    fun readsTavernStyleBase64Chunk() {
        val json = CardJson.buildV2(sampleCard())
        val base64 = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))

        val restored = StCardCodec.read(pngWithTextChunk(StCardCodec.CHUNK_V2, base64))

        assertEquals("林岚", restored?.name)
        assertEquals(listOf("fixture", "中文"), restored?.tags)
    }

    @Test
    fun stillReadsPlainJsonChunkFromOlderBuilds() {
        val bytes = pngWithTextChunk(StCardCodec.CHUNK_V2, CardJson.buildV2(sampleCard()))

        assertEquals("林岚", StCardCodec.read(bytes)?.name)
    }

    @Test
    fun writeKeepsTheGivenImageAndReplacesItsCardChunks() {
        val image =
            pngWithRawChunks(
                listOf(
                    "IHDR" to headerChunk(512, 768),
                    "IDAT" to byteArrayOf(9, 8, 7),
                    "tEXt" to textChunkData(StCardCodec.CHUNK_V2, "old card"),
                    "IEND" to ByteArray(0),
                ),
            )

        val bytes = StCardCodec.write(sampleCard(), image)

        assertEquals(512 to 768, ihdrSize(bytes))
        assertEquals(byteArrayOf(9, 8, 7).toList(), chunksOf(bytes).first { it.first == "IDAT" }.second.toList())
        assertEquals(listOf(StCardCodec.CHUNK_V2, StCardCodec.CHUNK_V3), PngCodec.readTextChunks(bytes).keys.toList())
        assertEquals("林岚", StCardCodec.read(bytes)?.name)
    }

    @Test
    fun writeFallsBackToPlaceholderWhenImageIsUnusable() {
        val bytes = StCardCodec.write(sampleCard(), "not a png".toByteArray())

        assertEquals(PLACEHOLDER_SIZE to PLACEHOLDER_SIZE, ihdrSize(bytes))
        assertEquals("林岚", StCardCodec.read(bytes)?.name)
    }

    private fun sampleCard() =
        CharacterCard(
            name = "林岚",
            description = "旧书店的店员。",
            personality = "话少。",
            scenario = "深夜的旧书店。",
            firstMessage = "「要买书，还是躲雨？」",
            alternateGreetings = listOf("「今天关得早。」"),
            tags = listOf("fixture", "中文"),
        )

    private companion object {
        const val SEED = 11
        const val PLACEHOLDER_SIZE = 64
    }
}
