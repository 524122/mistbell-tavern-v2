package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置故事的版本与摘要闸门：对不上就是没有定义，不拿别的版本硬套。 */
class BuiltInStoriesTest {
    @Test
    fun rainyBookstoreIsFoundOnlyWithMatchingVersionAndDigest() {
        val story = BuiltInStories.rainyBookstore
        val binding = story.binding()

        assertEquals(story, BuiltInStories.find(binding))
        assertNull(BuiltInStories.find(binding.copy(version = 2)))
        assertNull(BuiltInStories.find(binding.copy(digest = "stale")))
        assertNull(BuiltInStories.find(binding.copy(storyId = "other")))
    }

    @Test
    fun rainyBookstoreStartsWithTheBookstoreAndKeepsHiddenKeysForThePlayer() {
        val story = BuiltInStories.rainyBookstore

        assertNotNull(story.scene(story.initialScene))
        assertEquals("雨夜书店", story.scene(story.initialScene)?.label)
        val vigor = story.keys.first { it.path == BuiltInStories.KEY_VIGOR }
        assertEquals(StateType.NUMBER, vigor.type)
        assertEquals(StateVisibility.MODEL, vigor.visibility)
        val clue = story.keys.first { it.path == BuiltInStories.KEY_CLUE_BELL }
        assertEquals(StateVisibility.MODEL, clue.visibility)
        assertTrue(clue.hiddenUntilRevealed)
        val tracks = story.keys.first { it.path == BuiltInStories.KEY_TRACKS_VISIBLE }
        assertEquals(StateVisibility.PLAYER, tracks.visibility)
        assertTrue(BuiltInStories.find(story.binding()) != null)
    }
}
