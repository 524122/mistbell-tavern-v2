package com.mistbell.tavern.data.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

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
    }
}
