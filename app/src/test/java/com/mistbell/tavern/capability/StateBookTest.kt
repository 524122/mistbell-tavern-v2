package com.mistbell.tavern.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 状态只接受自己的写者。拒绝时原值留在调用方手里，不会被写回旧数。 */
class StateBookTest {
    @Test
    fun playerCannotOverwriteRuleValue() {
        val before = listOf(StateCell(BuiltInPlay.VIGOR, "40"))
        val result =
            StateBook.apply(
                BuiltInPlay.keys,
                before,
                StateWrite(BuiltInPlay.VIGOR, "80", StateWriter.PLAYER),
            )

        assertTrue(result is StateResult.Rejected)
        assertEquals("40", before.first().value)
    }

    @Test
    fun outOfRangePlayerWriteDoesNotStick() {
        val result =
            StateBook.apply(
                BuiltInPlay.keys,
                emptyList(),
                StateWrite(BuiltInPlay.COIN, "10000", StateWriter.PLAYER),
            )

        assertEquals(StateBook.OUT_OF_RANGE, (result as StateResult.Rejected).reason)
    }

    @Test
    fun playerWriteCanonicalizesSet() {
        val result =
            StateBook.apply(
                BuiltInPlay.keys,
                emptyList(),
                StateWrite(BuiltInPlay.TAGS, "lamp, tea", StateWriter.PLAYER),
            )

        assertEquals("lamp,tea", (result as StateResult.Applied).cell.value)
    }

    @Test
    fun lockedCellRejectsItsOwnWriter() {
        val locked = listOf(StateCell(BuiltInPlay.COIN, "2", locked = true))
        val result =
            StateBook.apply(
                BuiltInPlay.keys,
                locked,
                StateWrite(BuiltInPlay.COIN, "3", StateWriter.PLAYER),
            )

        assertEquals(StateBook.LOCKED, (result as StateResult.Rejected).reason)
        assertEquals("2", locked.first().value)
    }

    @Test
    fun retiredCellStaysRetired() {
        val retired =
            StateBook.retire(BuiltInPlay.keys, emptyList(), BuiltInPlay.COIN, StateWriter.PLAYER)
                as StateResult.Applied
        val again =
            StateBook.apply(
                BuiltInPlay.keys,
                listOf(retired.cell),
                StateWrite(BuiltInPlay.COIN, "1", StateWriter.PLAYER),
            )

        assertEquals(StateBook.RETIRED, (again as StateResult.Rejected).reason)
        assertEquals("0", retired.cell.value)
    }
}
