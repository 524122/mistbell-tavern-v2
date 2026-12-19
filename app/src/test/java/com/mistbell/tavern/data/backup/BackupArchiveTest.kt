package com.mistbell.tavern.data.backup

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 备份文件读写的纯 JVM 回归：往返、损坏、旧版本、缺件与大文件。
 */
class BackupArchiveTest {
    @Test
    fun readsBackWhatWasWritten() =
        runTest {
            val payload = samplePayload()
            val portraits = mapOf("p1" to byteArrayOf(1, 2, 3))

            val bytes = BackupArchive.write(payload, portraits, 1000L, "0.1.0")

            val result = BackupArchive.read(bytes)
            assertTrue(result is BackupReadResult.Ok)
            val archive = (result as BackupReadResult.Ok).archive
            assertEquals(payload, archive.payload)
            assertArrayEquals(byteArrayOf(1, 2, 3), archive.portraits["p1"])
            assertEquals(1000L, archive.manifest.exportedAt)
        }

    @Test
    fun refusesFileThatIsNotABackup() =
        runTest {
            val result = BackupArchive.read(byteArrayOf(1, 2, 3))

            assertEquals(BackupFailure.NOT_A_BACKUP, (result as BackupReadResult.Failed).reason)
        }

    @Test
    fun refusesDamagedData() =
        runTest {
            val bytes = BackupArchive.write(samplePayload(), emptyMap(), 1L, "0.1.0")
            val entries = unzip(bytes).toMutableMap()
            entries["data.json"] = byteArrayOf(9, 9, 9)

            val result = BackupArchive.read(zipOf(entries))

            assertEquals(BackupFailure.DAMAGED, (result as BackupReadResult.Failed).reason)
        }

    @Test
    fun refusesBackupWithoutManifest() =
        runTest {
            val result = BackupArchive.read(zipOf(mapOf("data.json" to byteArrayOf(1))))

            assertEquals(BackupFailure.MISSING_PART, (result as BackupReadResult.Failed).reason)
        }

    @Test
    fun refusesNewerFormatVersion() =
        runTest {
            val bytes = BackupArchive.write(samplePayload(), emptyMap(), 1L, "0.1.0")
            val entries = unzip(bytes).toMutableMap()
            val manifest = String(entries.getValue("manifest.json"), Charsets.UTF_8)
            entries["manifest.json"] =
                manifest.replace("\"formatVersion\":1", "\"formatVersion\":2").toByteArray()

            val result = BackupArchive.read(zipOf(entries))

            assertEquals(BackupFailure.UNSUPPORTED_VERSION, (result as BackupReadResult.Failed).reason)
        }

    @Test
    fun refusesPayloadWithBrokenReference() =
        runTest {
            val broken =
                samplePayload().let { payload ->
                    payload.copy(
                        conversations =
                            payload.conversations.map { conversation ->
                                conversation.copy(characterId = 999)
                            },
                    )
                }
            val bytes = BackupArchive.write(broken, emptyMap(), 1L, "0.1.0")

            val result = BackupArchive.read(bytes)

            assertEquals(BackupFailure.INVALID_CONTENT, (result as BackupReadResult.Failed).reason)
        }

    @Test
    fun keepsBigArchiveIntact() =
        runTest {
            val big = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
            val bytes = BackupArchive.write(samplePayload(), mapOf("p1" to big), 1L, "0.1.0")

            val result = BackupArchive.read(bytes)

            assertTrue(result is BackupReadResult.Ok)
            assertArrayEquals(big, (result as BackupReadResult.Ok).archive.portraits["p1"])
        }

    @Test
    fun digestIsFixedLengthAndDependsOnContent() {
        val first = BackupDigests.hex("一样的".toByteArray())
        val second = BackupDigests.hex("一样的".toByteArray())
        val other = BackupDigests.hex("不一样".toByteArray())

        assertEquals(64, first.length)
        assertEquals(first, second)
        assertTrue(first != other)
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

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
}
