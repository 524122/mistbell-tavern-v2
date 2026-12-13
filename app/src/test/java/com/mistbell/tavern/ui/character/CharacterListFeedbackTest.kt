package com.mistbell.tavern.ui.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索计数用筛出来的人数。已经有角色时不再铺开整张欢迎卡。 */
class CharacterListFeedbackTest {
    @Test
    fun theCountFollowsTheVisibleRows() {
        assertEquals("2 位", CharacterListFeedback.countLabel(2))
        assertEquals("1 位", CharacterListFeedback.countLabel(1))
        assertEquals("0 位", CharacterListFeedback.countLabel(0))
    }

    @Test
    fun theWelcomeCardFoldsOnceACharacterExists() {
        assertTrue(CharacterListFeedback.showFullWelcome(0))
        assertFalse(CharacterListFeedback.showFullWelcome(1))
        assertFalse(CharacterListFeedback.showFullWelcome(2))
    }
}
