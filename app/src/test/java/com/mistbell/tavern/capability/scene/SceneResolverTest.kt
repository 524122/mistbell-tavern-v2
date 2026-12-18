package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.story.RainyBookstoreStory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 行动只来自当前场景与成立的前提；令牌与前提复核不泄露隐藏条件。 */
class SceneResolverTest {
    private val story = RainyBookstoreStory.definition

    @Test
    fun bookstoreOffersItsOwnActionsInDefinitionOrder() {
        val offers = ActionResolver.offers(snapshot(RainyBookstoreStory.SCENE_BOOKSTORE))

        assertEquals(
            listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
            offers.map { it.actionId },
        )
        assertEquals(listOf("翻看旧账本", "进入森林"), offers.map { it.label })
        assertTrue(offers.all { it.token.sceneId == RainyBookstoreStory.SCENE_BOOKSTORE })
        assertTrue(offers.all { it.token.storyId == story.id && it.token.version == story.version })
        assertTrue(offers.all { it.risk == null })
    }

    @Test
    fun hiddenPrerequisiteRemovesTheActionWithoutLeakingTheKey() {
        val revealed =
            snapshot(
                RainyBookstoreStory.SCENE_BOOKSTORE,
                cells = listOf(StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true")),
            )

        val offers = ActionResolver.offers(revealed)

        assertEquals(listOf(RainyBookstoreStory.ACTION_ENTER_FOREST), offers.map { it.actionId })
        val text = offers.joinToString(" ") { it.label + " " + it.risk.orEmpty() }
        assertFalse(text.contains("钟声"))
        assertFalse(text.contains(RainyBookstoreStory.KEY_CLUE_BELL))
    }

    @Test
    fun forestActionsDependOnVisibleTracksAndKeepThePublicRisk() {
        val open = ActionResolver.offers(snapshot(RainyBookstoreStory.SCENE_FOREST))
        assertEquals(
            listOf(
                RainyBookstoreStory.ACTION_READ_TRACKS,
                RainyBookstoreStory.ACTION_FOLLOW_TRACKS,
                RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
            ),
            open.map { it.actionId },
        )
        assertEquals(
            "感知检定，失败消耗 5 点体力",
            open.first { it.actionId == RainyBookstoreStory.ACTION_READ_TRACKS }.risk,
        )

        val tracksGone =
            snapshot(
                RainyBookstoreStory.SCENE_FOREST,
                cells = listOf(StateCell(RainyBookstoreStory.KEY_TRACKS_VISIBLE, "false")),
            )
        assertEquals(
            listOf(
                RainyBookstoreStory.ACTION_READ_TRACKS,
                RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
            ),
            ActionResolver.offers(tracksGone).map { it.actionId },
        )
    }

    @Test
    fun missingBindingWrongVersionOrConflictOffersNoActions() {
        assertTrue(ActionResolver.offers(PlaySnapshot()).isEmpty())
        assertTrue(ActionResolver.offers(snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, gate = Gate.UNBOUND)).isEmpty())
        assertTrue(
            ActionResolver.offers(
                snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, gate = Gate.OTHER_VERSION),
            ).isEmpty(),
        )
        assertTrue(ActionResolver.offers(snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, gate = Gate.CONFLICT)).isEmpty())
        assertTrue(ActionResolver.offers(snapshot("nowhere")).isEmpty())
    }

    @Test
    fun decideAcceptsOnlyTheCurrentLeafAndRevision() {
        val current = snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, leaf = 7L, revision = 2L)
        val offer = ActionResolver.offers(current).first()

        assertTrue(ActionResolver.decide(current, offer.actionId, offer.token) is ActionDecision.Allowed)
        assertEquals(
            ActionDecision.Rejected(ActionResolver.STALE),
            ActionResolver.decide(
                snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, leaf = 8L, revision = 2L),
                offer.actionId,
                offer.token,
            ),
        )
        assertEquals(
            ActionDecision.Rejected(ActionResolver.STALE),
            ActionResolver.decide(
                snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, leaf = 7L, revision = 3L),
                offer.actionId,
                offer.token,
            ),
        )
        assertEquals(
            ActionDecision.Rejected(ActionResolver.STALE),
            ActionResolver.decide(
                snapshot(RainyBookstoreStory.SCENE_FOREST, leaf = 7L, revision = 2L),
                offer.actionId,
                offer.token,
            ),
        )
    }

    @Test
    fun decideRefusesAnUnavailableActionWithoutNamesOfHiddenConditions() {
        val current = snapshot(RainyBookstoreStory.SCENE_BOOKSTORE, leaf = 1L, revision = 0L)
        val offer = ActionResolver.offers(current).first()
        val revealed =
            snapshot(
                RainyBookstoreStory.SCENE_BOOKSTORE,
                cells = listOf(StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true")),
                leaf = 1L,
                revision = 0L,
            )
        val decision = ActionResolver.decide(revealed, offer.actionId, offer.token)

        assertEquals(ActionDecision.Rejected(ActionResolver.UNAVAILABLE), decision)
        val reason = (decision as ActionDecision.Rejected).reason
        assertFalse(reason.contains("钟声"))
        assertFalse(reason.contains(RainyBookstoreStory.KEY_CLUE_BELL))
        assertEquals(
            ActionDecision.Rejected(ActionResolver.UNAVAILABLE),
            ActionResolver.decide(current, "nowhere", offer.token),
        )
    }

    @Test
    fun actionSeedOnlyDependsOnPersistedIdsAndActionId() {
        val first = ActionSeed.of(1L, 2L, RainyBookstoreStory.ACTION_LOOK_LEDGER)

        assertEquals(-1347574797231405817L, first)
        assertEquals(first, ActionSeed.of(1L, 2L, RainyBookstoreStory.ACTION_LOOK_LEDGER))
        assertFalse(first == ActionSeed.of(1L, 3L, RainyBookstoreStory.ACTION_LOOK_LEDGER))
        assertFalse(first == ActionSeed.of(2L, 2L, RainyBookstoreStory.ACTION_LOOK_LEDGER))
        assertFalse(first == ActionSeed.of(1L, 2L, RainyBookstoreStory.ACTION_READ_TRACKS))
    }

    @Test
    fun fixedSeedsPickBothOutcomesForTheForestCheck() {
        val spec = CheckSpec(RainyBookstoreStory.KEY_VIGOR, RainyBookstoreStory.CHECK_DIFFICULTY)
        val failed =
            SkillCheck.roll(
                emptyList(),
                story.keys,
                ActionSeed.of(1L, 1L, RainyBookstoreStory.ACTION_READ_TRACKS),
                spec,
            )
        val passed =
            SkillCheck.roll(
                emptyList(),
                story.keys,
                ActionSeed.of(1L, 2L, RainyBookstoreStory.ACTION_READ_TRACKS),
                spec,
            )

        assertFalse(failed.success)
        assertEquals(1, failed.roll)
        assertEquals(8, failed.modifier)
        assertEquals(RainyBookstoreStory.CHECK_DIFFICULTY, failed.difficulty)
        assertTrue(passed.success)
        assertEquals(20, passed.roll)
        assertEquals(8, passed.modifier)
    }

    private fun snapshot(
        sceneId: String?,
        cells: List<StateCell> = emptyList(),
        gate: Gate = Gate.BOUND,
        leaf: Long? = 10L,
        revision: Long = 1L,
    ): PlaySnapshot =
        PlaySnapshot(
            scene =
                SceneState(
                    binding = if (gate == Gate.UNBOUND) null else story.binding(),
                    sceneId = sceneId,
                    sceneLabel = sceneId?.let { story.scene(it)?.label },
                    conflict = if (gate == Gate.CONFLICT) "场景冲突" else null,
                    keys = story.keys,
                ),
            cells = cells,
            definition = if (gate == Gate.UNBOUND || gate == Gate.OTHER_VERSION) null else story,
            activeLeafId = leaf,
            revision = revision,
        )

    private enum class Gate {
        BOUND,
        UNBOUND,
        OTHER_VERSION,
        CONFLICT,
    }
}
