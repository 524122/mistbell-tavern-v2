package com.mistbell.tavern.data.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单值覆盖，多值并存；点名旧取值才作废那一条。锁定的不动。 */
class FactLifecycleTest {
    @Test
    fun singleValueSupersedesADifferentObject() {
        val old = fact(1, "店员", "works_at", "书店")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "店员", "works_at", "茶馆")))

        assertEquals(listOf(1L), update.supersedeIds)
        assertEquals("茶馆", update.inserts.single().objectText)
    }

    @Test
    fun sameObjectIsARestatement() {
        val old = fact(1, "店员", "works_at", "书店")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "店员", "works_at", "书店")))

        assertTrue(update.supersedeIds.isEmpty())
        assertTrue(update.inserts.isEmpty())
    }

    @Test
    fun likesCoexistUntilTheOldObjectIsNamed() {
        val old = fact(1, "角色", "likes", "春雨", "角色喜欢春雨")
        val silent = FactLifecycle.integrate(listOf(old), listOf(fact(0, "角色", "likes", "冬雪", "喜欢冬雪")))
        val named =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "角色", "likes", "冬雪", "不再喜欢春雨，已改为冬雪")),
            )

        assertTrue(silent.supersedeIds.isEmpty())
        assertEquals(1, silent.inserts.size)
        assertEquals(listOf(1L), named.supersedeIds)
    }

    @Test
    fun lockedRowStays() {
        val old = fact(1, "店员", "works_at", "书店").copy(status = FactStatus.LOCKED)
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "店员", "works_at", "茶馆")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("茶馆", update.inserts.single().objectText)
    }

    @Test
    fun duplicateRestatementStillRetiresTheOtherSingleValue() {
        val dock = fact(1, "旅人", "works_at", "码头", "我在码头做事")
        val shop = fact(2, "旅人", "works_at", "书店", "我在书店帮工")
        val update = FactLifecycle.integrate(listOf(dock, shop), listOf(fact(0, "旅人", "works_at", "书店", "我还是在书店帮工")))

        assertEquals(listOf(1L), update.supersedeIds)
        assertTrue(update.inserts.isEmpty())
    }

    @Test
    fun dislikeOfTheSameObjectRetiresTheOldLike() {
        val old = fact(1, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "林岚", "dislikes", "春雨", "林岚不再喜欢春雨了")))

        assertEquals(listOf(1L), update.supersedeIds)
    }

    @Test
    fun cancelledPreferenceRetiresOldPreferenceRows() {
        val rain = fact(1, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val fall = fact(2, "林岚", "likes", "秋天", "林岚改喜欢秋天")
        val cancel =
            fact(0, "林岚", "has_preference", "不喜欢任何季节（取消了偏好）", "林岚取消了偏好")
        val update = FactLifecycle.integrate(listOf(rain, fall), listOf(cancel))

        assertEquals(setOf(1L, 2L), update.supersedeIds.toSet())
        assertEquals(1, update.inserts.size)
    }

    @Test
    fun cancelledPreferenceOnlyRetiresTheSameCategory() {
        val rain = fact(1, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val tea = fact(2, "林岚", "likes", "茶", "林岚喜欢喝茶")
        val peanut = fact(3, "林岚", "dislikes", "花生", "林岚不喜欢吃花生")
        val cancel = fact(0, "林岚", "has_preference", "不喜欢任何季节（取消了偏好）", "林岚什么季节都不喜欢")

        val update = FactLifecycle.integrate(listOf(rain, tea, peanut), listOf(cancel))

        assertEquals(listOf(1L), update.supersedeIds)
        assertEquals(1, update.inserts.size)
    }

    @Test
    fun cancellationRetiresNullSourceSeedUnderActivePath() {
        val rain = fact(9, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val hot = fact(10, "林岚", "likes", "热茶", "冬天我喜欢喝热茶")
        val peanut = fact(11, "林岚", "dislikes", "花生", "林岚不喜欢吃花生")
        val lockedTea = fact(12, "林岚", "likes", "茶", "林岚喜欢茶").copy(status = FactStatus.LOCKED)
        val cancel =
            fact(0, "林岚", "has_preference", "不喜欢任何季节（取消了偏好）", "林岚什么季节都不喜欢")
        val incoming =
            listOf(
                fact(0, "林岚", "likes", "桂花茶", "林岚喜欢桂花茶"),
                fact(0, "用户", "works_at", "书店", "我在书店帮工"),
                cancel,
                fact(0, "林岚", "dislikes", "茶", "林岚不再喜欢茶"),
            )

        val update =
            FactLifecycle.integrate(listOf(rain, hot, peanut, lockedTea), incoming, setOf(16L, 17L, 18L, 19L))

        assertEquals(listOf(9L), update.supersedeIds)
    }

    @Test
    fun cancelledSeasonPreferenceDoesNotRetireLookalikeFoods() {
        val rain = fact(1, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val roll = fact(2, "林岚", "likes", "春卷", "林岚喜欢吃春卷")
        val okra = fact(3, "林岚", "likes", "秋葵", "林岚喜欢吃秋葵")
        val tea = fact(4, "林岚", "likes", "冬瓜茶", "林岚喜欢喝冬瓜茶")
        val hotTea = fact(5, "林岚", "likes", "热茶", "冬天我喜欢喝热茶")
        val cancel = fact(0, "林岚", "has_preference", "不喜欢任何季节（取消了偏好）", "林岚什么季节都不喜欢")

        val update = FactLifecycle.integrate(listOf(rain, roll, okra, tea, hotTea), listOf(cancel))

        assertEquals(listOf(1L), update.supersedeIds)
    }

    @Test
    fun dislikingNamedDrinksKeepsOtherDrinks() {
        val tea = fact(1, "林岚", "likes", "茶", "林岚喜欢喝茶")
        val juice = fact(2, "林岚", "likes", "果汁", "林岚喜欢喝果汁")
        val dislike = fact(0, "林岚", "dislikes", "茶", "茶和咖啡都不喜欢")

        val update = FactLifecycle.integrate(listOf(tea, juice), listOf(dislike))

        assertEquals(listOf(1L), update.supersedeIds)
        assertEquals("茶", update.inserts.single().objectText)
    }

    @Test
    fun explicitlyCancellingDrinkPreferencesRetiresDrinksOnly() {
        val tea = fact(1, "林岚", "likes", "热茶", "冬天我喜欢喝热茶")
        val juice = fact(2, "林岚", "likes", "果汁", "林岚喜欢喝果汁")
        val rain = fact(3, "林岚", "likes", "春雨", "林岚喜欢春雨")
        val cancel = fact(0, "林岚", "has_preference", "取消了偏好", "林岚什么饮品都不喜欢了")

        val update = FactLifecycle.integrate(listOf(tea, juice, rain), listOf(cancel))

        assertEquals(listOf(1L, 2L), update.supersedeIds)
    }

    @Test
    fun oppositeAfterUnlockIsRetiredByRestatement() {
        val locked = fact(1, "林岚", "likes", "茶", "林岚喜欢茶").copy(status = FactStatus.LOCKED)
        val dislike = fact(2, "林岚", "dislikes", "茶", "林岚不再喜欢茶")
        val repeat = fact(0, "林岚", "dislikes", "茶", "林岚不再喜欢茶")
        val whileLocked = FactLifecycle.integrate(listOf(locked, dislike), listOf(repeat))
        val unlocked = locked.copy(status = FactStatus.ACTIVE)
        val afterUnlock = FactLifecycle.integrate(listOf(unlocked, dislike), listOf(repeat))

        assertTrue(whileLocked.supersedeIds.isEmpty())
        assertEquals(listOf(1L), afterUnlock.supersedeIds)
        assertTrue(afterUnlock.inserts.isEmpty())
    }

    @Test
    fun cancelledPreferenceLeavesOffPathRowsAlone() {
        val onPath = fact(1, "林岚", "likes", "春雨", "林岚喜欢春雨").copy(sourceMessageId = 10L)
        val offPath = fact(2, "林岚", "likes", "冬雪", "林岚喜欢冬雪").copy(sourceMessageId = 20L)
        val cancel = fact(0, "林岚", "has_preference", "不喜欢任何季节（取消了偏好）", "林岚什么季节都不喜欢")

        val update = FactLifecycle.integrate(listOf(onPath, offPath), listOf(cancel), setOf(10L))

        assertEquals(listOf(1L), update.supersedeIds)
    }

    @Test
    fun restatingMultiValueDoesNotRetireAnotherValue() {
        val tea = fact(1, "角色", "likes", "茶", "角色喜欢茶")
        val bread = fact(2, "角色", "likes", "面包", "角色喜欢面包")
        val again = fact(0, "角色", "likes", "茶", "这杯茶我还是喜欢")

        val update = FactLifecycle.integrate(listOf(tea, bread), listOf(again))

        assertTrue(update.supersedeIds.isEmpty())
        assertTrue(update.inserts.isEmpty())
    }

    @Test
    fun repeatedCancellationKeepsOneActiveDeclaration() {
        val cancel = fact(1, "林岚", "has_preference", "什么季节都不喜欢", "林岚什么季节都不喜欢")
        val autumn = fact(2, "林岚", "likes", "秋天", "林岚喜欢秋天")
        val again = fact(0, "林岚", "has_preference", "什么季节都不喜欢", "林岚什么季节都不喜欢")

        val update = FactLifecycle.integrate(listOf(cancel, autumn), listOf(again))

        assertEquals(listOf(2L), update.supersedeIds)
        assertTrue(update.inserts.isEmpty())
    }

    @Test
    fun otherRelationDoesNotTouchOldRows() {
        val old = fact(1, "路人", "other", "路灯")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "路人", "other", "月亮")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals(1, update.inserts.size)
    }

    private fun fact(
        id: Long,
        subject: String,
        relation: String,
        objectText: String,
        raw: String = subject + relation + objectText,
    ): MemoryFact =
        MemoryFact(
            id = id,
            subject = subject,
            relation = relation,
            objectText = objectText,
            type = relation,
            status = FactStatus.ACTIVE,
            sourceMessageId = null,
            rawText = raw,
            importance = 1.0,
        )
}
