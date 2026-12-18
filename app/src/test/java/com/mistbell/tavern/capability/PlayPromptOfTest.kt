package com.mistbell.tavern.capability

import com.mistbell.tavern.capability.scene.FoldedPlay
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.capability.scene.SceneState
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.repository.sceneOf
import com.mistbell.tavern.story.RainyBookstoreStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下一轮提示词带什么由折叠快照决定：故事、冲突与旧会话各走各的路，不互相借默认值。 */
class PlayPromptOfTest {
    private val story = RainyBookstoreStory.definition
    private val check =
        StoredCheck(4, BuiltInPlay.DIFFICULTY, 8, false, "体力 90 改为 70。", id = 7, pendingPrompt = true)

    @Test
    fun resolvedStoryInjectsSceneStoryKeysAndPendingChecksEvenWithTheOldSwitchOff() {
        val snapshot =
            PlaySnapshot(
                scene =
                    SceneState(
                        binding = story.binding(),
                        sceneId = RainyBookstoreStory.SCENE_FOREST,
                        sceneLabel = "森林岔路",
                        keys = story.keys,
                    ),
                cells = listOf(StateCell(RainyBookstoreStory.KEY_VIGOR, "70")),
                latestCheck = check,
                pendingChecks = listOf(check),
            )

        val prompt = playPromptOf(snapshot, enabled = false)

        assertTrue(prompt.include)
        assertTrue(prompt.includeState)
        assertEquals("森林岔路", prompt.scene)
        assertEquals(story.keys, prompt.keys)
        assertEquals(listOf(check), prompt.checks)
    }

    @Test
    fun conflictKeepsExistingStateButNeverInjectsASceneName() {
        val scene =
            SceneState(
                binding = story.binding(),
                conflict = "场景条件冲突",
                keys = story.keys,
            )
        val withState =
            playPromptOf(
                PlaySnapshot(
                    scene = scene,
                    cells = listOf(StateCell(RainyBookstoreStory.KEY_VIGOR, "70")),
                    pendingChecks = listOf(check),
                ),
                enabled = false,
            )
        val empty = playPromptOf(PlaySnapshot(scene = scene), enabled = true)

        assertNull(withState.scene)
        assertTrue(withState.include)
        assertTrue(withState.includeState)
        assertEquals(listOf(check), withState.checks)
        assertFalse(empty.include)
    }

    @Test
    fun unavailableStoryInjectsOnlySavedPublicCellsAndStillNarratesTheCheck() {
        val vigor = StateCell(BuiltInPlay.VIGOR, "65")
        val secret = StateCell("clue.secret", "true")
        val mark = StateCell(BuiltInPlay.MARK, "true")
        val scene =
            sceneOf(
                stored = story.binding(),
                definition = null,
                folded = FoldedPlay(cells = listOf(vigor, secret, mark), pendingChecks = listOf(check)),
            )
        val prompt =
            playPromptOf(
                PlaySnapshot(scene = scene, cells = listOf(vigor, secret, mark), pendingChecks = listOf(check)),
                enabled = false,
            )
        val text =
            PromptBuilder.build(
                PromptRequest(
                    card = CharacterCard(name = "店员"),
                    history =
                        listOf(
                            MessageEntity(
                                id = 1,
                                conversationId = 1,
                                role = "user",
                                content = "早",
                                createdAt = 1,
                            ),
                        ),
                    userInput = "继续",
                    macros = MacroContext.of(CharacterCard(name = "店员"), "旅人"),
                    play = prompt,
                ),
            ).messages.joinToString("\n") { it.content }

        assertEquals(listOf(BuiltInPlay.VIGOR), prompt.keys.map { it.path })
        assertTrue(prompt.includeState)
        assertEquals(listOf(check), prompt.checks)
        assertNull(prompt.scene)
        assertTrue(text.contains("体力 65"))
        assertTrue(text.contains(SkillCheck.prose(check)))
        assertFalse(text.contains("体力 80"))
        assertFalse(text.contains("钱"))
        assertFalse(text.contains("姿态"))
        assertFalse(text.contains("暗记"))
        assertFalse(text.contains("clue.secret"))
    }

    @Test
    fun sceneConflictDoesNotFillUnsavedStoryDefaults() {
        val clue = StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true")
        val scene =
            sceneOf(
                stored = story.binding(),
                definition = story,
                folded = FoldedPlay(conflict = "场景转换的起点接不上", cells = listOf(clue)),
            )
        val prompt = playPromptOf(PlaySnapshot(scene = scene, cells = listOf(clue)), enabled = false)
        val text =
            PromptBuilder.build(
                PromptRequest(
                    card = CharacterCard(name = "店员"),
                    history = emptyList(),
                    userInput = "继续",
                    macros = MacroContext.of(CharacterCard(name = "店员"), "旅人"),
                    play = prompt,
                ),
            ).messages.joinToString("\n") { it.content }

        assertEquals(listOf(RainyBookstoreStory.KEY_CLUE_BELL), prompt.keys.map { it.path })
        assertTrue(text.contains("钟声线索"))
        assertFalse(text.contains("体力"))
        assertFalse(text.contains("足迹"))
    }

    @Test
    fun legacyEnabledConversationUsesTheBuiltInKeysWithoutAScene() {
        val pendingOnly =
            playPromptOf(
                PlaySnapshot(latestCheck = check, pendingChecks = listOf(check)),
                enabled = false,
            )
        val enabled = playPromptOf(PlaySnapshot(), enabled = true)
        val idle = playPromptOf(PlaySnapshot(), enabled = false)

        assertNull(pendingOnly.scene)
        assertTrue(pendingOnly.include)
        assertFalse(pendingOnly.includeState)
        assertEquals(listOf(check), pendingOnly.checks)
        assertTrue(enabled.include)
        assertEquals(BuiltInPlay.keys, enabled.keys)
        assertNull(enabled.scene)
        assertFalse(idle.include)
    }
}
