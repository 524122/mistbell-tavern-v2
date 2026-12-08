package com.mistbell.tavern.data.avatar

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 立绘存放处的纯 JVM 回归：存取、覆盖、删除，以及"别的角色的图不能被牵连"。
 */
class AvatarStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun storesAndReadsBackTheSameBytes() {
        val store = store()

        store.write(KEY_7, byteArrayOf(1, 2, 3))

        assertArrayEquals(byteArrayOf(1, 2, 3), store.read(KEY_7))
    }

    @Test
    fun readsNullWhenNothingStored() {
        val store = store()

        assertNull(store.read(KEY_7))
        assertNull(store.read(null))
    }

    @Test
    fun nullKeyDoesNotReadOrDeleteAPortraitFile() {
        val store = store()
        store.write(KEY_7, byteArrayOf(9))

        assertNull(store.read(null))
        assertTrue(store.delete(null))
        assertArrayEquals(byteArrayOf(9), store.read(KEY_7))
    }

    @Test
    fun overwritesTheStoredAvatar() {
        val store = store()
        store.write(KEY_7, byteArrayOf(1))
        store.write(KEY_7, byteArrayOf(2, 2))

        assertArrayEquals(byteArrayOf(2, 2), store.read(KEY_7))
    }

    @Test
    fun deletesOnlyTheGivenPortrait() {
        val store = store()
        store.write(KEY_7, byteArrayOf(1))
        store.write(KEY_8, byteArrayOf(2))

        store.delete(KEY_7)

        assertNull(store.read(KEY_7))
        assertArrayEquals(byteArrayOf(2), store.read(KEY_8))
    }

    @Test
    fun failedWriteLeavesThePreviousAvatarAndNoTempFile() {
        val root = File(folder.root, "avatars")
        val store = AvatarStore(root)
        store.write(KEY_7, byteArrayOf(1, 2, 3))
        val temp = File(root, "$KEY_7.png.tmp")
        assertTrue(temp.mkdir())

        var threw = false
        try {
            store.write(KEY_7, byteArrayOf(9))
        } catch (ignored: IOException) {
            threw = true
        }

        assertTrue(threw)
        assertArrayEquals(byteArrayOf(1, 2, 3), store.read(KEY_7))
        assertFalse(temp.exists())
    }

    @Test
    fun deletingAnAbsentAvatarIsNotAnError() {
        assertTrue(store().delete(KEY_7))
        assertTrue(store().delete(null))
    }

    @Test
    fun discardsInterruptedPortraitFiles() {
        AvatarStore(File(folder.root, "missing")).discardInterrupted(emptySet())

        val store = store()
        store.write(KEY_7, byteArrayOf(1))
        val root = File(folder.root, "avatars")
        File(root, "$KEY_7.png.tmp").writeBytes(byteArrayOf(4))
        File(root, "$KEY_8.png.tmp").writeBytes(byteArrayOf(2))
        File(root, "9.png").writeBytes(byteArrayOf(3))
        File(root, "note.txt").writeBytes(byteArrayOf(5))
        store.stage(byteArrayOf(9))

        store.discardInterrupted(setOf(KEY_7))

        assertArrayEquals(byteArrayOf(1), store.read(KEY_7))
        assertFalse(File(root, "$KEY_7.png.tmp").exists())
        assertFalse(File(root, "$KEY_8.png.tmp").exists())
        assertFalse(File(root, "9.png").exists())
        assertTrue(File(root, "note.txt").exists())
        assertTrue(root.listFiles()!!.none { it.name.startsWith("stage-") })
    }

    @Test
    fun publishesOntoThePortraitKeyAndDiscardRemovesIt() {
        val store = store()

        val staged = store.stage(byteArrayOf(4, 5))
        staged.publish()

        assertArrayEquals(byteArrayOf(4, 5), store.read(staged.key))
        assertFalse(staged.file.exists())
        assertTrue(staged.discard())
        assertNull(store.read(staged.key))
    }

    @Test
    fun deleteReturnsFalseWhenThePortraitCannotBeRemoved() {
        val root = File(folder.root, "avatars")
        val store = AvatarStore(root)
        val stuck = File(root, "$KEY_7.png")
        assertTrue(stuck.mkdirs())
        assertTrue(File(stuck, "keep").createNewFile())

        try {
            assertFalse(store.delete(KEY_7))
            assertTrue(stuck.exists())
        } finally {
            File(stuck, "keep").delete()
            stuck.delete()
        }
    }

    private fun store() = AvatarStore(File(folder.root, "avatars"))

    private companion object {
        const val KEY_7 = "7"
        const val KEY_8 = "8"
    }
}
