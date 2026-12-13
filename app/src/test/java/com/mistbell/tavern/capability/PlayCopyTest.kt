package com.mistbell.tavern.capability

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
    fun toggleNamesTheClickAndTheSheetSaysItIsATrial() {
        val off = PlayCopy.toggle(sending = false, settling = false, playEnabled = false)
        val on = PlayCopy.toggle(sending = false, settling = false, playEnabled = true)
        val waiting = PlayCopy.toggle(sending = true, settling = false, playEnabled = true)
        val settling = PlayCopy.toggle(sending = false, settling = true, playEnabled = false)

        assertEquals("开启玩法", off.label)
        assertTrue(off.enabled)
        assertEquals("关闭玩法", on.label)
        assertTrue(on.enabled)
        assertEquals("回复结束后再切换", waiting.label)
        assertFalse(waiting.enabled)
        assertEquals("开启玩法", settling.label)
        assertFalse(settling.enabled)
        assertTrue(PlayCopy.INTRO.startsWith("测试玩法"))
        assertTrue(PlayCopy.INTRO.contains("探路不跟角色卡或当前剧情挂钩"))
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
