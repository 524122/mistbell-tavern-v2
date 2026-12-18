package com.mistbell.tavern.story

import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateVisibility
import com.mistbell.tavern.capability.scene.StoryBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内置故事的版本与摘要闸门，以及带规则与纯聊天两份作品的内容边界。 */
class BuiltInStoriesTest {
    private val story = RainyBookstoreStory.definition

    @Test
    fun rainyBookstoreIsFoundOnlyWithMatchingVersionAndDigest() {
        val binding = story.binding()

        assertEquals(story, BuiltInStories.find(binding))
        assertNull(BuiltInStories.find(binding.copy(version = 2)))
        assertNull(BuiltInStories.find(binding.copy(digest = "stale")))
        assertNull(BuiltInStories.find(binding.copy(storyId = "other")))
    }

    @Test
    fun rainyBookstoreStartsWithTheBookstoreAndKeepsHiddenKeysForThePlayer() {
        assertNotNull(story.scene(story.initialScene))
        assertEquals("雨夜书店", story.scene(story.initialScene)?.label)
        val vigor = story.keys.first { it.path == RainyBookstoreStory.KEY_VIGOR }
        assertEquals(StateType.NUMBER, vigor.type)
        assertEquals(StateVisibility.MODEL, vigor.visibility)
        val clue = story.keys.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }
        assertEquals(StateVisibility.MODEL, clue.visibility)
        assertTrue(clue.hiddenUntilRevealed)
        val tracks = story.keys.first { it.path == RainyBookstoreStory.KEY_TRACKS_VISIBLE }
        assertEquals(StateVisibility.PLAYER, tracks.visibility)
        assertTrue(BuiltInStories.find(story.binding()) != null)
    }

    @Test
    fun builtInEntriesListTheRuleStoryAndThePlainComparisonStory() {
        assertEquals(
            listOf(RainyBookstoreStory.KEY, ShiftCoverStory.KEY),
            BuiltInStories.entries.map { it.key },
        )
        val rules = BuiltInStories.entry(RainyBookstoreStory.KEY)
        val plain = BuiltInStories.entry(ShiftCoverStory.KEY)

        assertTrue(rules?.hasRules == true)
        assertEquals(story, rules?.definition)
        assertFalse(plain?.hasRules == true)
        assertNull(plain?.definition)
        assertNull(BuiltInStories.find(StoryBinding(ShiftCoverStory.KEY, 1, "none")))
        assertNull(BuiltInStories.entry("missing"))
    }

    @Test
    fun builtInCardsKeepTheirOwnOpeningAndThePlainCardNeverDeclaresRules() {
        val rulesCard = RainyBookstoreStory.card
        val plainCard = ShiftCoverStory.card

        assertEquals("林岚", rulesCard.name)
        assertEquals("「要买书，还是躲雨？」", rulesCard.firstMessage)
        assertEquals("林岚", plainCard.name)
        assertTrue(plainCard.firstMessage.contains("哪天有空"))
        assertTrue(plainCard.tags.contains(ShiftCoverStory.TITLE))
        assertTrue(rulesCard.tags.contains(RainyBookstoreStory.TITLE))
    }
}
