package com.mistbell.tavern.data.memory

import com.mistbell.tavern.core.Digest
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抽取提示词的摘要是回放闸门。
 *
 * 改一个字，冻结哈希会红。录制对不上时，回放在解析模型输出之前停下。
 */
class ExtractDigestTest {
    @Test
    fun extractPromptHashIsFrozen() {
        assertEquals(FROZEN_EXTRACT, Digest.sha256(ExtractPrompts.EXTRACT))
    }

    @Test
    fun digestChangesWhenThePromptChanges() {
        val before = Ledgers.digest(Phase.EXTRACT, Digest.sha256(ExtractPrompts.EXTRACT), emptyList())
        val after = Ledgers.digest(Phase.EXTRACT, Digest.sha256(ExtractPrompts.EXTRACT + "。"), emptyList())

        assertNotEquals(before, after)
    }

    @Test
    fun replayReadsTheRecordingWhenTheDigestMatches() {
        val facts = ExtractionReplay.replay(recording("extract-recording.json"))

        assertEquals(1, facts.size)
        assertEquals("书店", facts[0].objectText)
        assertEquals(SOURCE_ID, facts[0].sourceMessageId)
    }

    @Test
    fun replayStopsBeforeParsingWhenTheDigestDoesNotMatch() {
        val thrown =
            runCatching {
                ExtractionReplay.replay(recording("extract-recording-stale.json"))
            }.exceptionOrNull()

        assertTrue(thrown is ReplayStopped)
    }

    private fun recording(name: String): ExtractionRecording {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/" + name))
        return stream.bufferedReader(Charsets.UTF_8).use { reader -> ExtractionReplay.read(reader.readText()) }
    }

    private companion object {
        const val FROZEN_EXTRACT = "86bdcb6ca7a84d2250e672d79377019e92e32c5ea630db92c03c34bbf2ffe802"
        const val SOURCE_ID = 7L
    }
}
