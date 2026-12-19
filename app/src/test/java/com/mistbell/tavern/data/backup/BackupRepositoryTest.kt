package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.AvatarStore
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.repository.TransactionRunner
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 备份与恢复的纯 JVM 回归：往返一致、合并改名、覆盖清空、失败不留东西。
 */
class BackupRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun exportAndRestoreBringBackTheWholeStory() =
        runTest {
            val source = sampleData()
            val sourceAvatars = AvatarStore(File(folder.root, "source"))
            sourceAvatars.write("p1", byteArrayOf(7, 8, 9))

            val exported = repository(source, sourceAvatars).exportArchive("0.1.0")

            val target = FakeBackupData()
            val targetAvatars = AvatarStore(File(folder.root, "target"))
            val archive = (BackupArchive.read(exported.bytes) as BackupReadResult.Ok).archive
            val outcome = repository(target, targetAvatars).restore(archive, RestoreMode.MERGE)

            assertTrue(outcome is RestoreOutcome.Restored)
            assertEquals(1, target.characters.size)
            val character = target.characters.single()
            assertEquals("林岚", character.name)
            assertNotNull(character.portraitKey)
            assertArrayEquals(byteArrayOf(7, 8, 9), targetAvatars.read(character.portraitKey))
            assertEquals(3, target.messages.size)
            assertEquals(2, target.messages.count { it.parentId != null })
            val conversation = target.conversations.single()
            assertNotNull(conversation.activeLeafMessageId)
            val leaf = target.messages.single { it.id == conversation.activeLeafMessageId }
            assertEquals("后门外的岔路", leaf.content)
            assertEquals("locked", target.memories.single().status)
            assertEquals(1, target.playEntries.count { it.pendingPrompt })
            assertEquals("bookstore", target.storyBindings.single().storyId)
            assertEquals(1, target.bindings.size)
            assertEquals(1, target.ledgers.size)
            assertEquals("旅人", target.settings.single { it.key == "user_name" }.value)
        }

    @Test
    fun mergeKeepsLocalStoriesAndRenamesConflicts() =
        runTest {
            val source = sampleData()
            val sourceAvatars = AvatarStore(File(folder.root, "source2"))
            sourceAvatars.write("p1", byteArrayOf(1))
            val exported = repository(source, sourceAvatars).exportArchive("0.1.0")

            val target = FakeBackupData()
            target.characters +=
                CharacterEntity(
                    id = 5,
                    name = "林岚",
                    cardJson = "{}",
                    createdAt = 1L,
                    updatedAt = 1L,
                )
            target.settings += SettingEntity(key = "user_name", value = "本地名字")
            val archive = (BackupArchive.read(exported.bytes) as BackupReadResult.Ok).archive

            repository(target, AvatarStore(File(folder.root, "target2"))).restore(archive, RestoreMode.MERGE)

            assertEquals(2, target.characters.size)
            assertEquals("林岚", target.characters.single { it.id == 5L }.name)
            assertTrue(target.characters.any { it.name == "林岚（备份 1）" })
            assertEquals("本地名字", target.settings.single { it.key == "user_name" }.value)
        }

    @Test
    fun overwriteReplacesLocalStories() =
        runTest {
            val source = sampleData()
            val sourceAvatars = AvatarStore(File(folder.root, "source3"))
            sourceAvatars.write("p1", byteArrayOf(1))
            val exported = repository(source, sourceAvatars).exportArchive("0.1.0")

            val target = FakeBackupData()
            val targetAvatars = AvatarStore(File(folder.root, "target3"))
            target.characters +=
                CharacterEntity(
                    id = 5,
                    name = "旧角色",
                    cardJson = "{}",
                    createdAt = 1L,
                    updatedAt = 1L,
                    portraitKey = "old-p",
                )
            // 同名的旧角色：覆盖恢复要把它清掉，恢复出来的角色该用原来的名字，不带后缀。
            target.characters +=
                CharacterEntity(
                    id = 6,
                    name = "林岚",
                    cardJson = "{}",
                    createdAt = 1L,
                    updatedAt = 1L,
                )
            targetAvatars.write("old-p", byteArrayOf(3))
            val archive = (BackupArchive.read(exported.bytes) as BackupReadResult.Ok).archive

            repository(target, targetAvatars).restore(archive, RestoreMode.OVERWRITE)

            assertEquals(1, target.characters.size)
            assertEquals("林岚", target.characters.single().name)
            assertNull(targetAvatars.read("old-p"))
            assertNotNull(target.characters.single().portraitKey)
        }

    @Test
    fun failedRestoreRollsBackAndLeavesNoPortrait() =
        runTest {
            val source = sampleData()
            val sourceAvatars = AvatarStore(File(folder.root, "source4"))
            sourceAvatars.write("p1", byteArrayOf(1))
            val exported = repository(source, sourceAvatars).exportArchive("0.1.0")

            val target = FakeBackupData()
            val targetRoot = File(folder.root, "target4")
            val targetAvatars = AvatarStore(targetRoot)
            val archive = (BackupArchive.read(exported.bytes) as BackupReadResult.Ok).archive

            val outcome = repository(target, targetAvatars, failOn = "message").restore(archive, RestoreMode.MERGE)

            assertTrue(outcome is RestoreOutcome.Failed)
            assertTrue(target.characters.isEmpty())
            assertEquals(0, targetRoot.listFiles()?.size)
        }

    @Test
    fun ackStillPointsToItsCheckWhenTheAckComesFirst() =
        runTest {
            val payload = samplePayload()
            val ack = payload.playEntries.single { it.kind == "ack" }
            // 把确认行挪到判定前面：恢复不能靠「确认行写在判定之后」这个假设。
            val reordered =
                payload.copy(
                    playEntries = listOf(ack) + payload.playEntries.filter { it.kind != "ack" },
                )
            val bytes = BackupArchive.write(reordered, emptyMap(), 0L, "test")
            val archive = BackupArchive.read(bytes) as BackupReadResult.Ok

            val target = FakeBackupData()
            repository(target, AvatarStore(File(folder.root, "target6")))
                .restore(archive.archive, RestoreMode.MERGE)

            val check = target.playEntries.single { it.kind == "check" && it.path == "store.shelf" }
            val restoredAck = target.playEntries.single { it.kind == "ack" }
            assertEquals(check.id.toString(), restoredAck.path)
        }

    @Test
    fun backupCarriesNoProviderConfiguration() =
        runTest {
            val source = sampleData()

            val exported = repository(source, AvatarStore(File(folder.root, "source5"))).exportArchive("0.1.0")

            val data = String(unzip(exported.bytes).getValue("data.json"), Charsets.UTF_8)
            assertTrue(!data.contains("192.168.1.10"))
            assertTrue(!data.contains("qwen"))
        }

    private fun repository(
        data: FakeBackupData,
        avatars: AvatarStore,
        failOn: String? = null,
    ): BackupRepository =
        BackupRepository(
            store = FakeBackupStore(data),
            writer = FakeBackupWriter(data, failOn),
            extras = FakeBackupExtraWriter(data),
            avatars = avatars,
            transactions = RollbackTransactions(data),
        )

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    /**
     * 假事务：块抛错就把写入撤掉。
     *
     * 真机上 Room 的事务会在提交前失败时丢掉未提交的写入，这里手动还原。
     */
    private class RollbackTransactions(
        private val data: FakeBackupData,
    ) : TransactionRunner {
        override suspend fun <T> invoke(block: suspend () -> T): T {
            val snapshot = data.snapshotState()
            return try {
                block()
            } catch (failure: Throwable) {
                data.restoreState(snapshot)
                throw failure
            }
        }
    }
}
