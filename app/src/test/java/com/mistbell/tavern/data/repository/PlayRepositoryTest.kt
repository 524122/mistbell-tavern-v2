package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.ActionDecision
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.OfferToken
import com.mistbell.tavern.capability.scene.PlayFold
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StoryBinding
import com.mistbell.tavern.capability.scene.StoryCatalog
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.pendingCheck
import com.mistbell.tavern.data.play.scene
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 仓库层的路径锚定与场景恢复。
 *
 * 用假 DAO 与可切换的路径来源覆盖仓储行为；真实 Room 事务与迁移在设备侧测试里另测。
 */
class PlayRepositoryTest {
    private val dao = FakePlayDao()
    private val paths = FakePaths()
    private val repository = PlayRepository(dao, paths, ImmediateTransactions, BuiltInStories)
    private val story = RainyBookstoreStory.definition

    @Test
    fun boundStoryStartsAtInitialSceneAndOrdinaryCardsHaveNoScene() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            val bound = repository.scene(CONVERSATION)
            val ordinary = repository.scene(OTHER)

            assertEquals(story.id, bound.binding?.storyId)
            assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, bound.sceneId)
            assertEquals("雨夜书店", bound.sceneLabel)
            assertNull(bound.conflict)
            assertEquals(story.keys, bound.keys)
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                ActionResolver.offers(repository.read(CONVERSATION)).map { it.actionId },
            )
            assertNull(ordinary.binding)
            assertNull(ordinary.sceneId)
            assertNull(ordinary.sceneLabel)
            assertEquals(BuiltInPlay.keys, ordinary.keys)
        }

    @Test
    fun mismatchedStoryVersionIsAConflictAndBindingIsNotOverwritten() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            repository.bindStory(CONVERSATION, StoryBinding(story.id, story.version + 1, story.digest), NOW + 1)
            val kept = repository.scene(CONVERSATION).binding
            val conflict = PlayRepository(dao, paths, ImmediateTransactions, StoryCatalog { null }).scene(CONVERSATION)

            assertEquals(story.binding(), kept)
            assertNotNull(conflict.conflict)
            assertNull(conflict.sceneId)
            assertNull(conflict.sceneLabel)
            dao.insert(entry(kind = "cell", path = BuiltInPlay.VIGOR, value = "65", anchor = null))
            val withCell = PlayRepository(dao, paths, ImmediateTransactions, StoryCatalog { null }).scene(CONVERSATION)
            // 键表是完整目录：故事定义读不出来时退到内置表，
            // 提示词要哪几个键由组装层自己过滤，玩家栏照着目录显示已结算的状态。
            assertEquals(BuiltInPlay.keys, withCell.keys)
        }

    @Test
    fun brokenPathDoesNotOfferTheInitialScene() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            paths.path = null

            val snapshot = repository.read(CONVERSATION)
            val moved =
                repository.transition(
                    SceneTransitionWrite(
                        conversationId = CONVERSATION,
                        toScene = RainyBookstoreStory.SCENE_FOREST,
                        anchorMessageId = 1,
                        now = NOW,
                    ),
                )

            val forged =
                OfferToken(
                    story.id,
                    story.version,
                    RainyBookstoreStory.SCENE_BOOKSTORE,
                    99L,
                    snapshot.revision,
                )

            assertEquals(PlayFold.CONFLICT_PATH, snapshot.scene.conflict)
            assertNull(snapshot.scene.sceneId)
            val look = ActionResolver.decide(snapshot, RainyBookstoreStory.ACTION_LOOK_LEDGER, forged)
            val enter = ActionResolver.decide(snapshot, RainyBookstoreStory.ACTION_ENTER_FOREST, forged)

            assertTrue(ActionResolver.offers(snapshot).isEmpty())
            assertTrue(look is ActionDecision.Rejected)
            assertTrue(enter is ActionDecision.Rejected)
            assertTrue(moved is SceneTransitionResult.Rejected)
        }

    @Test
    fun sceneTransitionFollowsTheActivePathAcrossSwitchAndRestart() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            paths.path = listOf(1, 2)
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                ActionResolver.offers(repository.read(CONVERSATION)).map { it.actionId },
            )

            val moved =
                repository.transition(
                    SceneTransitionWrite(
                        conversationId = CONVERSATION,
                        toScene = RainyBookstoreStory.SCENE_FOREST,
                        now = NOW,
                        expectedFrom = RainyBookstoreStory.SCENE_BOOKSTORE,
                        actionId = "bookstore.enter_forest",
                    ),
                )

            assertTrue(moved is SceneTransitionResult.Applied)
            assertEquals("森林岔路", repository.scene(CONVERSATION).sceneLabel)

            paths.path = listOf(1, 3)
            assertEquals("雨夜书店", repository.scene(CONVERSATION).sceneLabel)

            paths.path = listOf(1, 2)
            val restarted = PlayRepository(dao, paths, ImmediateTransactions, BuiltInStories)
            assertEquals("森林岔路", restarted.scene(CONVERSATION).sceneLabel)
        }

    @Test
    fun transitionRejectsUnknownTargetWrongOriginAndOffPathAnchor() =
        runTest {
            paths.path = listOf(1, 2)
            val noStory =
                repository.transition(
                    SceneTransitionWrite(CONVERSATION, RainyBookstoreStory.SCENE_FOREST, NOW),
                )
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            val unknown =
                repository.transition(
                    SceneTransitionWrite(CONVERSATION, "nowhere", NOW),
                )
            val wrongOrigin =
                repository.transition(
                    SceneTransitionWrite(
                        CONVERSATION,
                        RainyBookstoreStory.SCENE_FOREST,
                        NOW,
                        expectedFrom = RainyBookstoreStory.SCENE_FOREST,
                    ),
                )
            val offPath =
                repository.transition(
                    SceneTransitionWrite(
                        CONVERSATION,
                        RainyBookstoreStory.SCENE_FOREST,
                        NOW,
                        anchorMessageId = 99,
                    ),
                )

            assertTrue(noStory is SceneTransitionResult.Rejected)
            assertTrue(unknown is SceneTransitionResult.Rejected)
            assertTrue(wrongOrigin is SceneTransitionResult.Rejected)
            assertTrue(offPath is SceneTransitionResult.Rejected)
            assertEquals("雨夜书店", repository.scene(CONVERSATION).sceneLabel)
        }

    @Test
    fun transitionRejectsAHistoricalAncestorEvenWhenItIsOnThePath() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            paths.path = listOf(1, 2)
            val ancestor =
                repository.transition(
                    SceneTransitionWrite(
                        conversationId = CONVERSATION,
                        toScene = RainyBookstoreStory.SCENE_FOREST,
                        now = NOW,
                        anchorMessageId = 1,
                    ),
                )

            assertTrue(ancestor is SceneTransitionResult.Rejected)
            assertEquals("雨夜书店", repository.scene(CONVERSATION).sceneLabel)

            val leaf =
                repository.transition(
                    SceneTransitionWrite(
                        conversationId = CONVERSATION,
                        toScene = RainyBookstoreStory.SCENE_FOREST,
                        now = NOW,
                        anchorMessageId = 2,
                    ),
                )

            assertTrue(leaf is SceneTransitionResult.Applied)
            assertEquals("森林岔路", repository.scene(CONVERSATION).sceneLabel)
        }

    @Test
    fun brokenTransitionChainFailsClosedButChatStateRemainsReadable() =
        runTest {
            repository.bindStory(CONVERSATION, story.binding(), NOW)
            paths.path = listOf(1, 2)
            dao.insert(
                entry(
                    kind = "scene",
                    path = RainyBookstoreStory.SCENE_FOREST,
                    value = RainyBookstoreStory.SCENE_BOOKSTORE,
                    anchor = 2,
                ),
            )
            dao.insert(entry(kind = "cell", path = RainyBookstoreStory.KEY_VIGOR, value = "65", anchor = 2))

            val scene = repository.scene(CONVERSATION)
            val cells = repository.cells(CONVERSATION)

            assertNotNull(scene.conflict)
            assertNull(scene.sceneLabel)
            assertEquals("65", cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
        }

    @Test
    fun cellsAndChecksAreScopedToTheirOwnBranchAndRootBaselineIsShared() =
        runTest {
            paths.path = emptyList()
            repository.saveCell(cellWrite(RainyBookstoreStory.KEY_VIGOR, "80"))
            paths.path = listOf(1, 2)
            repository.saveCell(cellWrite(RainyBookstoreStory.KEY_VIGOR, "70"))
            repository.saveCheck(checkWrite("体力 80 改为 70。"))
            repository.saveCheck(checkWrite("线索已记下。"))

            assertEquals("70", repository.cells(CONVERSATION).single().value)
            assertEquals(listOf("体力 80 改为 70。", "线索已记下。"), repository.pendingChecks(CONVERSATION).map { it.changes })

            paths.path = listOf(1, 3)
            repository.saveCell(cellWrite(RainyBookstoreStory.KEY_VIGOR, "60"))
            assertEquals("60", repository.cells(CONVERSATION).single().value)
            assertTrue(repository.pendingChecks(CONVERSATION).isEmpty())

            paths.path = listOf(1)
            assertEquals("80", repository.cells(CONVERSATION).single().value)
        }

    @Test
    fun acknowledgementTargetsOnlyTheListedChecksOnThatLeaf() =
        runTest {
            paths.path = listOf(1, 2)
            repository.saveCheck(checkWrite("体力 80 改为 70。"))
            repository.saveCheck(checkWrite("线索已记下。"))
            val both = repository.pendingChecks(CONVERSATION)
            assertEquals(2, both.size)

            paths.path = listOf(1, 2, 4)
            repository.acknowledgeNarration(CONVERSATION, listOf(both[1].id), 4, NOW)
            repository.acknowledgeNarration(CONVERSATION, listOf(both[1].id), 4, NOW + 1)

            assertEquals(listOf(both[0].id), repository.pendingChecks(CONVERSATION).map { it.id })
            assertEquals(false, repository.latestCheck(CONVERSATION)?.pendingPrompt)
            assertEquals(both[0].id, repository.pendingCheck(CONVERSATION)?.id)

            paths.path = listOf(1, 2, 5)
            assertEquals(2, repository.pendingChecks(CONVERSATION).size)
            assertEquals(1, dao.list(CONVERSATION).count { it.kind == "ack" && it.anchorMessageId == 4L })
        }

    @Test
    fun legacyRowsAnchoredAtTheRootStayReadableButNoActionsOrStoryAreInvented() =
        runTest {
            val legacyCheck =
                entry(
                    kind = "check",
                    path = "",
                    value = "体力 80 改为 70。",
                    anchor = null,
                    check = StoredCheck(4, 12, 8, false, "体力 80 改为 70。", id = 1, pendingPrompt = true),
                )
            dao.insert(legacyCheck)
            dao.insert(entry(kind = "cell", path = BuiltInPlay.VIGOR, value = "70", anchor = null))
            paths.path = listOf(1, 2)

            val scene = repository.scene(CONVERSATION)
            val snapshot = repository.read(CONVERSATION)

            assertNull(scene.binding)
            assertNull(scene.sceneId)
            assertEquals("70", snapshot.cells.single().value)
            assertEquals(listOf("体力 80 改为 70。"), snapshot.pendingChecks.map { it.changes })

            paths.path = listOf(1, 3, 5)
            repository.acknowledgeNarration(CONVERSATION, listOf(1), 5, NOW)
            assertTrue(repository.pendingChecks(CONVERSATION).isEmpty())

            paths.path = listOf(1, 2)
            assertEquals(1, repository.pendingChecks(CONVERSATION).size)
        }

    private fun cellWrite(
        path: String,
        value: String,
    ) = CellWrite(
        conversationId = CONVERSATION,
        cell = StateCell(path, value),
        writer = "RULE",
        reason = "测试",
        turnId = NOW,
        updatedAt = NOW,
    )

    private fun checkWrite(changes: String) =
        CheckWrite(
            conversationId = CONVERSATION,
            check = StoredCheck(4, 12, 8, false, changes),
            turnId = NOW,
            createdAt = NOW,
        )

    private fun entry(
        kind: String,
        path: String,
        value: String,
        anchor: Long?,
        check: StoredCheck? = null,
    ) = PlayEntryEntity(
        conversationId = CONVERSATION,
        kind = kind,
        path = path,
        valueText = value,
        writer = "",
        reason = "",
        turnId = NOW,
        locked = false,
        retired = false,
        roll = check?.roll ?: 0,
        difficulty = check?.difficulty ?: 0,
        modifier = check?.modifier ?: 0,
        success = check?.success ?: false,
        schemaVersion = 1,
        updatedAt = NOW,
        pendingPrompt = check?.pendingPrompt ?: false,
        anchorMessageId = anchor,
    )

    private class FakePlayDao : PlayDao {
        private val entries = mutableListOf<PlayEntryEntity>()
        private val bindings = mutableMapOf<Long, StoryBindingEntity>()
        private var nextId = 1L

        override suspend fun list(conversationId: Long): List<PlayEntryEntity> {
            return entries.filter { it.conversationId == conversationId }.sortedBy { it.id }
        }

        override suspend fun insert(entity: PlayEntryEntity): Long {
            val id = nextId
            nextId += 1
            entries += entity.copy(id = id)
            return id
        }

        override suspend fun storyBinding(conversationId: Long): StoryBindingEntity? = bindings[conversationId]

        override suspend fun bindStory(entity: StoryBindingEntity): Long {
            if (entity.conversationId in bindings) return -1
            bindings[entity.conversationId] = entity
            return entity.conversationId
        }
    }

    private class FakePaths : PlayPathSource {
        var path: List<Long>? = emptyList()

        override suspend fun activePathIds(conversationId: Long): List<Long>? = path

        override suspend fun activeLeafId(conversationId: Long): Long? = path?.lastOrNull()
    }

    private companion object {
        const val CONVERSATION = 1L
        const val OTHER = 2L
        const val NOW = 100L
    }
}
