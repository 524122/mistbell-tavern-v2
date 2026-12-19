package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 玩法事件沿活跃路径折叠：共同祖先继承、分支独占、场景冲突失败即关闭、判定按路径确认。 */
class PlayFoldTest {
    private val scenes =
        listOf(
            SceneDefinition(START, "起点"),
            SceneDefinition(MIDDLE, "中转"),
            SceneDefinition(END, "终点"),
        )
    private val definition = definitionOf(scenes)

    @Test
    fun newStoryStartsAtItsInitialScene() {
        val folded = PlayFold.fold(definition, emptyList(), emptyList())

        assertEquals(START, folded.sceneId)
        assertEquals("起点", folded.sceneLabel)
        assertNull(folded.conflict)
    }

    @Test
    fun branchInheritsCommonAncestorAndKeepsItsOwnScene() {
        val events =
            listOf(
                transition(id = 1, anchor = 2, from = START, to = MIDDLE),
                transition(id = 2, anchor = 3, from = MIDDLE, to = END),
            )

        assertEquals(END, PlayFold.fold(definition, events, listOf(1, 2, 3)).sceneId)
        assertEquals(MIDDLE, PlayFold.fold(definition, events, listOf(1, 2)).sceneId)
        assertEquals(START, PlayFold.fold(definition, events, listOf(1)).sceneId)
    }

    @Test
    fun eventsAtTheSameNodeApplyInIdOrderAndRootComesFirst() {
        val events =
            listOf(
                cell(id = 10, anchor = null, path = "vigor", value = "90"),
                cell(id = 6, anchor = 2, path = "vigor", value = "70"),
                cell(id = 7, anchor = 2, path = "vigor", value = "75"),
            )

        val folded = PlayFold.fold(definition, events, listOf(1, 2))
        val vigor = folded.cells.first { it.path == "vigor" }

        assertEquals("75", vigor.value)
        assertEquals("90", PlayFold.fold(definition, events, listOf(1)).cells.first().value)
    }

    @Test
    fun eventsAnchoredOffTheActivePathDoNotLeak() {
        val events =
            listOf(
                cell(id = 1, anchor = null, path = "vigor", value = "80"),
                cell(id = 2, anchor = 2, path = "vigor", value = "70"),
                cell(id = 3, anchor = 3, path = "vigor", value = "60"),
            )

        assertEquals("70", PlayFold.fold(definition, events, listOf(1, 2, 4)).cells.first().value)
        assertEquals("60", PlayFold.fold(definition, events, listOf(1, 3, 5)).cells.first().value)
        assertEquals("80", PlayFold.fold(definition, events, listOf(1)).cells.first().value)
    }

    @Test
    fun unknownTargetOrBrokenChainIsAConflictButStateStillFolds() {
        val unknown = listOf(transition(id = 1, anchor = 1, from = START, to = "nowhere"))
        val broken = listOf(transition(id = 1, anchor = 1, from = END, to = MIDDLE))
        val state = listOf(cell(id = 2, anchor = null, path = "vigor", value = "65"))

        val missing = PlayFold.fold(definition, unknown, listOf(1))
        val chained = PlayFold.fold(definition, broken, listOf(1))
        val mixed = PlayFold.fold(definition, unknown + state, listOf(1))

        assertNotNull(missing.conflict)
        assertNull(missing.sceneId)
        assertNull(missing.sceneLabel)
        assertEquals(PlayFold.CONFLICT_UNKNOWN, missing.conflict)
        assertEquals(PlayFold.CONFLICT_CHAIN, chained.conflict)
        assertEquals("65", mixed.cells.first { it.path == "vigor" }.value)
    }

    @Test
    fun storyWithoutItsInitialSceneFailsClosed() {
        val broken =
            StoryDefinition.create(
                id = "broken",
                version = 1,
                initialScene = "missing",
                keys = emptyList(),
                scenes = listOf(SceneDefinition("other", "别处")),
            )

        val folded = PlayFold.fold(broken, emptyList(), emptyList())

        assertEquals(PlayFold.CONFLICT_INITIAL, folded.conflict)
        assertNull(folded.sceneId)
    }

    @Test
    fun pendingChecksAreDerivedPerPathAndConfirmedOnlyByLaterAcknowledgement() {
        val first = check(id = 1, anchor = 2, changes = "体力 80 改为 75。")
        val second = check(id = 2, anchor = 2, changes = "线索已记下。")
        val ackSecond = ack(id = 3, anchor = 4, checkId = 2)
        val onBranch = PlayFold.fold(definition, listOf(first, second, ackSecond), listOf(1, 2, 4))
        val otherBranch = PlayFold.fold(definition, listOf(first, second, ackSecond), listOf(1, 2, 5))
        val beforeAck = PlayFold.fold(definition, listOf(first, second), listOf(1, 2))

        assertEquals(listOf(1L), onBranch.pendingChecks.map { it.id })
        assertEquals(2L, onBranch.latestCheck?.id)
        assertEquals(false, onBranch.latestCheck?.pendingPrompt)
        assertEquals(listOf(1L, 2L), otherBranch.pendingChecks.map { it.id })
        assertEquals(listOf(1L, 2L), beforeAck.pendingChecks.map { it.id })
        assertTrue(beforeAck.latestCheck?.pendingPrompt == true)
    }

    @Test
    fun acknowledgementBeforeTheCheckOrFromAnotherBranchDoesNotClearIt() {
        val pending = check(id = 5, anchor = 2, changes = "体力 80 改为 75。")
        val earlyAck = ack(id = 6, anchor = 1, checkId = 5)
        val offPathAck = ack(id = 6, anchor = 9, checkId = 5)

        val early = PlayFold.fold(definition, listOf(earlyAck, pending), listOf(1, 2))
        val offPath = PlayFold.fold(definition, listOf(pending, offPathAck), listOf(1, 2, 4))

        assertEquals(listOf(5L), early.pendingChecks.map { it.id })
        assertEquals(listOf(5L), offPath.pendingChecks.map { it.id })
    }

    @Test
    fun narratedLegacyCheckIsNeverPendingAgain() {
        val old =
            check(id = 1, anchor = null, changes = "体力 80 改为 70。").let { event ->
                event.copy(check = event.check?.copy(pendingPrompt = false))
            }

        val folded = PlayFold.fold(definition, listOf(old), listOf(1))

        assertTrue(folded.pendingChecks.isEmpty())
        assertEquals(1L, folded.latestCheck?.id)
        assertEquals(false, folded.latestCheck?.pendingPrompt)
    }

    @Test
    fun stateEventsFoldLatestValueAndKeepLocks() {
        val events =
            listOf(
                PlayLogEvent(id = 1, kind = PlayEventKind.CELL, path = "vigor", value = "80"),
                PlayLogEvent(id = 2, kind = PlayEventKind.CELL, anchorMessageId = 2, path = "vigor", value = "70"),
                PlayLogEvent(
                    id = 3,
                    kind = PlayEventKind.CELL,
                    anchorMessageId = 2,
                    path = "vigor",
                    value = "70",
                    locked = true,
                ),
            )

        val folded = PlayFold.fold(definition, events, listOf(1, 2))

        assertEquals(listOf(StateCell("vigor", "70", locked = true)), folded.cells)
    }

    private fun definitionOf(scenes: List<SceneDefinition>) =
        StoryDefinition.create(
            id = "test.story",
            version = 1,
            initialScene = START,
            keys = emptyList(),
            scenes = scenes,
        )

    private fun transition(
        id: Long,
        anchor: Long?,
        from: String,
        to: String,
    ) = PlayLogEvent(
        id = id,
        kind = PlayEventKind.SCENE,
        anchorMessageId = anchor,
        path = from,
        value = to,
    )

    private fun cell(
        id: Long,
        anchor: Long?,
        path: String,
        value: String,
    ) = PlayLogEvent(id = id, kind = PlayEventKind.CELL, anchorMessageId = anchor, path = path, value = value)

    private fun check(
        id: Long,
        anchor: Long?,
        changes: String,
    ) = PlayLogEvent(
        id = id,
        kind = PlayEventKind.CHECK,
        anchorMessageId = anchor,
        check = StoredCheck(4, 12, 8, false, changes, id, pendingPrompt = true),
    )

    private fun ack(
        id: Long,
        anchor: Long?,
        checkId: Long,
    ) = PlayLogEvent(
        id = id,
        kind = PlayEventKind.NARRATED,
        anchorMessageId = anchor,
        path = checkId.toString(),
    )

    private companion object {
        const val START = "bookstore"
        const val MIDDLE = "forest"
        const val END = "tower"
    }
}
