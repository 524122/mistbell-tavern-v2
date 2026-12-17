package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.PlaySheet
import com.mistbell.tavern.capability.StateCell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 没有场景条件时，聊天不提供开关和固定探路；已经发生的变化仍然留在表面上。 */
class StorySurfaceTest {
    @Test
    fun ordinaryCardShowsNeitherSwitchNorProbeNorDefaultStats() {
        val surface = storySurface(PlaySheet.rows(emptyList()), checkPending = false, notice = null)

        assertFalse(surface.showSwitch)
        assertFalse(surface.showProbe)
        assertFalse(surface.showConsequences)
        assertEquals("", surface.summary)
    }

    @Test
    fun settledStateStaysVisibleWithoutOfferingAnotherProbe() {
        val rows = PlaySheet.rows(listOf(StateCell(BuiltInPlay.VIGOR, "75")))
        val surface = storySurface(rows, checkPending = false, notice = null)

        assertFalse(surface.showSwitch)
        assertFalse(surface.showProbe)
        assertTrue(surface.showConsequences)
        assertEquals("体力 75", surface.summary)
    }

    @Test
    fun sceneLabelShowsTheBarWithoutInventingStats() {
        val surface =
            storySurface(
                PlaySheet.rows(emptyList()),
                checkPending = false,
                notice = null,
                sceneLabel = "雨夜书店",
            )

        assertTrue(surface.showConsequences)
        assertEquals("雨夜书店", surface.sceneLabel)
        assertEquals("", surface.summary)
        assertFalse(surface.showSwitch)
        assertFalse(surface.showProbe)
    }

    @Test
    fun pendingCheckStaysVisibleWithoutANewRoll() {
        val surface = storySurface(PlaySheet.rows(emptyList()), checkPending = true, notice = null)

        assertFalse(surface.showSwitch)
        assertFalse(surface.showProbe)
        assertTrue(surface.showConsequences)
    }
}
