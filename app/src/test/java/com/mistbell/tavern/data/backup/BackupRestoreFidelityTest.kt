package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.repository.ImmediateTransactions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 恢复保真度的回归：角色名字、内置故事标记与玩法引用。
 *
 * 这三处都在设备核实里露过：
 * 源库允许角色重名，恢复时不该替作者改名；
 * 内置故事标记存的是角色 id，角色重映射之后它要跟着换；
 * 判定的确认行 path 存的是判定 id，判定换了新 id 它要跟着换。
 */
class BackupRestoreFidelityTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun namesInsideTheBackupKeepTheirOwnNames() =
        runTest {
            val target = FakeBackupData()

            restore(twoCharactersNamed("林岚"), target, RestoreMode.MERGE)

            assertEquals(listOf("林岚", "林岚"), target.characters.map { it.name })
        }

    @Test
    fun localConflictsGetSuffixesAndLocalCharactersStay() =
        runTest {
            val target = FakeBackupData()
            target.characters += CharacterEntity(id = 5, name = "林岚", cardJson = "{}", createdAt = 1L, updatedAt = 1L)

            restore(twoCharactersNamed("林岚"), target, RestoreMode.MERGE)

            assertEquals("林岚", target.characters.single { it.id == 5L }.name)
            assertEquals(
                listOf("林岚（备份 1）", "林岚（备份 2）"),
                target.characters.filter { it.id != 5L }.map { it.name },
            )
        }

    @Test
    fun overwriteKeepsTheOriginalNames() =
        runTest {
            val target = FakeBackupData()
            target.characters += CharacterEntity(id = 5, name = "林岚", cardJson = "{}", createdAt = 1L, updatedAt = 1L)

            restore(twoCharactersNamed("林岚"), target, RestoreMode.OVERWRITE)

            assertEquals(listOf("林岚", "林岚"), target.characters.map { it.name })
        }

    @Test
    fun builtinStoryMarkerFollowsTheRestoredCharacter() =
        runTest {
            val target = FakeBackupData()
            val payload =
                samplePayload().copy(
                    settings =
                        listOf(
                            BackupSetting(
                                key = "builtin_story.rainy_bookstore",
                                value = "1",
                                ref = SettingRef.CHARACTER,
                            ),
                        ),
                )

            restore(payload, target, RestoreMode.MERGE)

            val marker = target.settings.single { it.key == "builtin_story.rainy_bookstore" }
            assertEquals(target.characters.single().id.toString(), marker.value)
        }

    @Test
    fun markerWithoutItsCharacterIsNotWritten() =
        runTest {
            val target = FakeBackupData()
            val payload =
                samplePayload().copy(
                    settings =
                        listOf(
                            BackupSetting(
                                key = "builtin_story.rainy_bookstore",
                                value = "999",
                                ref = SettingRef.CHARACTER,
                            ),
                        ),
                )

            restore(payload, target, RestoreMode.MERGE)

            assertTrue(target.settings.none { it.key == "builtin_story.rainy_bookstore" })
        }

    @Test
    fun turnIdKeepsTimestampsAndRemapsMessageIds() =
        runTest {
            val target = FakeBackupData()

            restore(samplePayload(), target, RestoreMode.MERGE)

            val assistant = target.messages.single { it.content == "账本上写着钟声" }
            val check = target.playEntries.single { it.kind == "check" && it.path == "forest.spot" }
            val cell = target.playEntries.single { it.kind == "cell" }
            assertEquals(assistant.id, check.turnId)
            assertEquals(1_700_000_000_000L, cell.turnId)
        }

    @Test
    fun ackPathPointsToTheRestoredCheck() =
        runTest {
            val target = FakeBackupData()

            restore(samplePayload(), target, RestoreMode.MERGE)

            val check = target.playEntries.single { it.kind == "check" && it.path == "store.shelf" }
            val ack = target.playEntries.single { it.kind == "ack" }
            assertEquals(check.id.toString(), ack.path)
            assertEquals(check.id, ack.path.toLong())
        }

    @Test
    fun validatorRejectsAckWithoutItsCheck() =
        runTest {
            val payload =
                samplePayload().copy(
                    playEntries =
                        samplePayload().playEntries.map { entry ->
                            if (entry.kind == "ack") entry.copy(path = "999") else entry
                        },
                )

            val failure = runCatching { BackupValidator.validate(payload) }.exceptionOrNull()

            assertTrue(failure is BackupFormatException)
        }

    /** 一份备份里有两个同名角色：源库允许重名，那是这份故事本来的样子。 */
    private suspend fun twoCharactersNamed(name: String): BackupPayload {
        val payload = samplePayload()
        val first = payload.characters.first()
        return payload.copy(characters = payload.characters + first.copy(id = 99, name = name))
    }

    /** 直接把一份备份形状恢复进假库。 */
    private suspend fun restore(
        payload: BackupPayload,
        target: FakeBackupData,
        mode: RestoreMode,
    ): RestoreOutcome =
        BackupRestorer(
            store = FakeBackupStore(target),
            writer = FakeBackupWriter(target),
            extras = FakeBackupExtraWriter(target),
            avatars = AvatarStore(File(folder.root, "avatars")),
            transactions = ImmediateTransactions,
        ).restore(
            BackupArchiveData(
                manifest = BackupManifest(formatVersion = 1, exportedAt = 0L, appVersion = "test", dataSha256 = ""),
                payload = payload,
                portraits = emptyMap(),
            ),
            mode,
        )
}
