package com.mistbell.tavern.capability

import com.mistbell.tavern.story.RainyBookstoreStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 默认值、已经写下的下限，以及判定还要不要进下一轮，各有一句能分清的话。 */
class PlayCopyTest {
    @Test
    fun unsetVigorSaysItIsStillTheDefault() {
        val rows = PlaySheet.rows(emptyList())
        val vigor = rows.first { it.path == BuiltInPlay.VIGOR }
        val stance = rows.first { it.path == BuiltInPlay.STANCE }

        assertFalse(vigor.settled)
        assertTrue(vigor.ruleOwned)
        assertEquals(BuiltInPlay.VIGOR_DEFAULT, vigor.value)
        assertTrue(PlayCopy.status(vigor).contains("默认 80，还没改过"))
        assertTrue(PlayCopy.summary(rows).startsWith("体力 默认 80"))
        assertFalse(stance.ruleOwned)
        assertTrue(PlayCopy.status(stance).contains("默认 从容，还没改过"))
        assertEquals(BuiltInPlay.key(BuiltInPlay.STANCE)?.members, stance.members)
    }

    @Test
    fun storedZeroSaysItHasReachedTheFloor() {
        val vigor =
            PlaySheet.rows(listOf(StateCell(BuiltInPlay.VIGOR, "0")))
                .first { it.path == BuiltInPlay.VIGOR }

        assertTrue(vigor.settled)
        assertTrue(PlayCopy.status(vigor).contains("当前 0，已经到下限"))
        assertFalse(PlayCopy.status(vigor).contains("还没改过"))
    }

    @Test
    fun settledSummaryLeavesOutUntouchedDefaults() {
        val rows = PlaySheet.rows(listOf(StateCell(BuiltInPlay.VIGOR, "75")))

        assertEquals("体力 75", PlayCopy.settledSummary(rows))
        assertTrue(PlayCopy.summary(rows).contains("默认"))
    }

    @Test
    fun storyKeysUseTheirOwnLabelsAndMarkHiddenKeys() {
        val story = RainyBookstoreStory.definition
        val rows = PlaySheet.rows(listOf(StateCell(RainyBookstoreStory.KEY_VIGOR, "75")), story.keys)
        val vigor = rows.first { it.path == RainyBookstoreStory.KEY_VIGOR }
        val clue = rows.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }

        assertEquals("体力", vigor.label)
        assertTrue(vigor.settled)
        assertEquals("钟声线索", clue.label)
        assertTrue(clue.hidden)
        assertFalse(clue.settled)
        assertEquals("体力 75", PlayCopy.settledSummary(rows))
    }

    @Test
    fun pendingAndNarratedChecksSayWhetherTheyEnterTheNextReply() {
        val pending = sample(pending = true)
        val narrated = sample(pending = false)
        val pendingLine = PlayCopy.checkLine(pending)
        val narratedLine = PlayCopy.checkLine(narrated)

        assertTrue(pendingLine.contains("还没讲，下一次回复会补上这次结果。"))
        assertFalse(pendingLine.contains("更早的判定"))
        assertTrue(narratedLine.contains("这是更早的判定，不会再写进后面的回复。"))
        assertFalse(narratedLine.contains("还没讲"))
    }

    @Test
    fun booleanRowsSpeakInYesAndNoAndStayHiddenUntilRevealed() {
        val story = RainyBookstoreStory.definition
        val untouched = PlaySheet.rows(emptyList(), story.keys)
        val hiddenClue = untouched.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }
        assertTrue(hiddenClue.hidden)

        val rows =
            PlaySheet.rows(
                listOf(
                    StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true"),
                    StateCell(RainyBookstoreStory.KEY_TRACKS_VISIBLE, "false"),
                ),
                story.keys,
            )
        val clue = rows.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }
        val tracks = rows.first { it.path == RainyBookstoreStory.KEY_TRACKS_VISIBLE }

        assertFalse(clue.hidden)
        assertEquals("钟声线索 有", PlayCopy.settledSummary(listOf(clue)))
        assertEquals("足迹 没有", PlayCopy.settledSummary(listOf(tracks)))
    }

    private fun sample(pending: Boolean) =
        StoredCheck(
            roll = ROLL,
            difficulty = BuiltInPlay.DIFFICULTY,
            modifier = MODIFIER,
            success = false,
            changes = "体力 80 改为 70。",
            pendingPrompt = pending,
        )

    private companion object {
        const val ROLL = 4
        const val MODIFIER = 8
    }
}
