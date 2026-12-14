package com.mistbell.tavern.data.memory

import com.mistbell.tavern.core.PhaseDigest
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 离线回放。不打网络。
 *
 * 合成输出证明闸门、作废和选择器是串在一起的。
 * 冻结的 extraction-log.json 还不在仓库里时，真实回放这一支跳过。
 */
class RecordedReplayTest {
    @Test
    fun syntheticOutputPassesTheGateAndDropsTheOldLike() {
        val script = RecordedSessions.all().first()
        val log =
            ExtractionLog(
                model = "synthetic",
                keywordHits = 0,
                stale = 0,
                noise = 0,
                sessions = listOf(logged(script, SAMPLE)),
            )
        val score = RecordedScores.replay(log)

        assertEquals(PROBES, score.hits)
        assertEquals(PROBES, score.probes)
        assertEquals(0, score.stale)
        assertEquals(PROBES, score.noise)
    }

    @Test
    fun dislikeOfRainIsNotTheOldLike() {
        val facts =
            listOf(
                fact("likes", "春雨", "角色0喜欢春雨"),
                fact("likes", "冬雪", "不再喜欢春雨，已改为冬雪"),
                fact("dislikes", "春雨", "角色0不再喜欢春雨"),
            )
        val score = RecordedScores.score(facts, listOf("冬雪"))

        assertEquals(0, score.stale)
        assertEquals(1, score.hits)
    }

    @Test
    fun survivingLikeOfRainCountsAsStale() {
        val score = RecordedScores.score(listOf(fact("likes", "春雨", "角色0喜欢春雨")), emptyList())

        assertEquals(1, score.stale)
    }

    @Test
    fun frozenLogReplaysWithoutCallingTheNetwork() {
        val stream = javaClass.classLoader?.getResourceAsStream("fixtures/extraction-log.json")
        assumeTrue("还没有 12 会话的真实录制", stream != null)
        val log =
            requireNotNull(stream).bufferedReader(Charsets.UTF_8).use { reader ->
                ExtractionLogs.decode(reader.readText())
            }
        val score = RecordedScores.replay(log)

        assertEquals(RecordedSessions.COUNT, log.sessions.size)
        assertEquals(log.keywordHits, score.hits)
        assertEquals(log.stale, score.stale)
        assertEquals(log.noise, score.noise)
    }

    private fun fact(
        relation: String,
        objectText: String,
        raw: String,
    ): MemoryFact {
        return MemoryFact(
            id = 0L,
            subject = ACTOR,
            relation = relation,
            objectText = objectText,
            type = relation,
            status = FactStatus.ACTIVE,
            sourceMessageId = null,
            rawText = raw,
            importance = IMPORTANCE,
        )
    }

    private fun logged(
        script: SessionScript,
        output: String,
    ): LoggedSession {
        return LoggedSession(
            id = script.id,
            dialogue = script.dialogue,
            output = output,
            promptDigest = PhaseDigest.of(ExtractPrompts.EXTRACT, script.dialogue),
            expects = script.expects,
        )
    }

    private companion object {
        const val PROBES = 3
        const val ACTOR = "角色0"
        const val IMPORTANCE = 0.6
        const val SAMPLE =
            "{\"facts\":[" +
                "{\"subject\":\"店员0\",\"relation\":\"works_at\",\"object\":\"书店0\",\"type\":\"works_at\"," +
                "\"raw\":\"店员0在书店0工作\",\"importance\":0.6}," +
                "{\"subject\":\"角色0\",\"relation\":\"likes\",\"object\":\"春雨\",\"type\":\"likes\"," +
                "\"raw\":\"角色0喜欢春雨\",\"importance\":0.6}," +
                "{\"subject\":\"角色0\",\"relation\":\"owns\",\"object\":\"白猫0\",\"type\":\"owns\"," +
                "\"raw\":\"角色0有白猫0\",\"importance\":0.6}," +
                "{\"subject\":\"角色0\",\"relation\":\"likes\",\"object\":\"冬雪\",\"type\":\"likes\"," +
                "\"raw\":\"不再喜欢春雨，已改为冬雪\",\"importance\":0.6}," +
                "{\"subject\":\"路人\",\"relation\":\"other\",\"object\":\"路灯\",\"type\":\"other\"," +
                "\"raw\":\"路灯还亮着\",\"importance\":0.6}" +
                "]}"
    }
}
