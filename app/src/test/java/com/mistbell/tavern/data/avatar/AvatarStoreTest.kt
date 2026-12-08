package com.mistbell.tavern.data.avatar

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 立绘存放处的纯 JVM 回归：存取、覆盖、删除，以及"别的角色的图不能被牵连"。
 */
class AvatarStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun storesAndReadsBackTheSameBytes() {
        val store = store()

        store.write(7L, byteArrayOf(1, 2, 3))

        assertArrayEquals(byteArrayOf(1, 2, 3), store.read(7L))
    }

    @Test
    fun readsNullWhenNothingStored() {
        assertNull(store().read(7L))
    }

    @Test
    fun overwritesTheStoredAvatar() {
        val store = store()
        store.write(7L, byteArrayOf(1))
        store.write(7L, byteArrayOf(2, 2))

        assertArrayEquals(byteArrayOf(2, 2), store.read(7L))
    }

    @Test
    fun deletesOnlyTheGivenCharacter() {
        val store = store()
        store.write(7L, byteArrayOf(1))
        store.write(8L, byteArrayOf(2))

        store.delete(7L)

        assertNull(store.read(7L))
        assertArrayEquals(byteArrayOf(2), store.read(8L))
    }

    @Test
    fun deletingAnAbsentAvatarIsNotAnError() {
        val store = store()

        store.delete(7L)

        assertNull(store.read(7L))
    }

    private fun store() = AvatarStore(File(folder.root, "avatars"))
}
