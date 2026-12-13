package com.mistbell.tavern.ui.character

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 确认框要点名角色，并写明级联去掉、不能恢复的内容。 */
class CharacterDeleteCopyTest {
    @Test
    fun titleNamesTheCharacter() {
        assertEquals("删除「林岚」？", CharacterDeleteCopy.title("林岚"))
        assertEquals("删除「林岚」？", CharacterDeleteCopy.title("  林岚  "))
    }

    @Test
    fun blankNameDoesNotAskToDeleteAnEmptyTitle() {
        assertEquals("删除「这位角色」？", CharacterDeleteCopy.title(""))
        assertEquals("删除「这位角色」？", CharacterDeleteCopy.title("   "))
    }

    @Test
    fun bodyNamesWhatGoesAwayAndThatItCannotBeUndone() {
        assertTrue(CharacterDeleteCopy.BODY.contains("对话"))
        assertTrue(CharacterDeleteCopy.BODY.contains("记得的事"))
        assertTrue(CharacterDeleteCopy.BODY.contains("世界书"))
        assertTrue(CharacterDeleteCopy.BODY.contains("立绘"))
        assertTrue(CharacterDeleteCopy.BODY.contains("不能恢复"))
        assertFalse(CharacterDeleteCopy.CONFIRM == CharacterDeleteCopy.DISMISS)
    }
}
