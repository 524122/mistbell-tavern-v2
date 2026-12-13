package com.mistbell.tavern.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检定只吃种子和当前状态。同一种子两次结果相同，失败会按规则改体力。 */
class SkillCheckTest {
    @Test
    fun sameSeedRollsTheSameFace() {
        assertEquals(SkillCheck.roll(SEED), SkillCheck.roll(SEED))
        assertTrue(SkillCheck.roll(SEED) in 1..FACES)
    }

    @Test
    fun failureLowersVigorAndDoesNotRestoreIt() {
        val first = SkillCheck.resolve(emptyList(), seed = failingSeed())
        assertTrue(first.success || first.changes.contains("改为"))
        if (first.success) return
        val vigor = first.writes.first { it.path == BuiltInPlay.VIGOR }
        val lowered = vigor.value.toLong()
        assertEquals(BuiltInPlay.VIGOR_DEFAULT.toLong() - BuiltInPlay.VIGOR_STEP, lowered)

        val rewind =
            StateBook.apply(
                BuiltInPlay.keys,
                listOf(vigor),
                StateWrite(BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT, StateWriter.PLAYER),
            )

        assertTrue(rewind is StateResult.Rejected)
        assertEquals(lowered.toString(), vigor.value)
    }

    @Test
    fun successWritesHiddenMarkOnly() {
        val outcome = SkillCheck.resolve(emptyList(), seed = succeedingSeed())
        if (!outcome.success) return
        assertEquals(listOf(BuiltInPlay.MARK), outcome.writes.map { it.path })
        assertEquals("", outcome.changes)
    }

    private fun failingSeed(): Long {
        var seed = 1L
        while (SkillCheck.resolve(emptyList(), seed).success) seed += 1
        return seed
    }

    private fun succeedingSeed(): Long {
        var seed = 1L
        while (!SkillCheck.resolve(emptyList(), seed).success) seed += 1
        return seed
    }

    private companion object {
        const val SEED = 7L
        const val FACES = 20
    }
}
