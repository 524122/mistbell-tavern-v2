package com.mistbell.tavern.data.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单值覆盖，多值并存；点名旧取值才作废那一条。未知关系只去重。锁定的不动。 */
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
    fun otherRelationDoesNotTouchOldRows() {
        val old = fact(1, "路人", "other", "路灯")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "路人", "other", "月亮")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals(1, update.inserts.size)
    }

    @Test
    fun unknownRelationOnlyDeduplicates() {
        val old = fact(1, "旅人", "wears", "斗篷")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "旅人", "wears", "皮甲")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals(1, update.inserts.size)
    }

    @Test
    fun aliasRelationSharesTheKey() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "旅人", "has_item", "铁剑")))

        assertTrue(update.supersedeIds.isEmpty())
        assertTrue(update.inserts.isEmpty())
    }

    @Test
    fun indicatorWordDoesNotSupersedeAMultiValue() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "旅人", "owns", "盾", "我还拥有这面盾")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("盾", update.inserts.single().objectText)
    }

    @Test
    fun shortNameContainmentDoesNotSupersede() {
        val old = fact(1, "旅人", "owns", "剑")
        val update = FactLifecycle.integrate(listOf(old), listOf(fact(0, "旅人", "owns", "铁剑", "我有一把铁剑")))

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals(1, update.inserts.size)
    }

    /** 只点名不算换掉：「我保留铁剑，又买了盾牌」是要留着铁剑。 */
    @Test
    fun namingTheOldValueIsNotEnoughWhenItIsKept() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "盾牌", "我保留铁剑，又买了盾牌")),
            )

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("盾牌", update.inserts.single().objectText)
    }

    /** 新取值包含旧取值：铁剑鞘不是铁剑，两条并存。 */
    @Test
    fun aRefinedValueIsAnotherThing() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "铁剑鞘", "我买了一把铁剑鞘")),
            )

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals(1, update.inserts.size)
    }

    /** 换掉的动作得指着旧取值：「卖掉木弓」不能把「铁剑」作废掉。 */
    @Test
    fun aReplacementOfAnotherThingDoesNotTouchTheOldValue() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "盾牌", "我保留铁剑，卖掉木弓，买了盾牌")),
            )

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("盾牌", update.inserts.single().objectText)
    }

    /** 否定说法不算换掉：「我没有卖掉铁剑」不能把铁剑作废掉。 */
    @Test
    fun aNegatedReplacementDoesNotTouchTheOldValue() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "钢剑", "我没有卖掉铁剑")),
            )

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("钢剑", update.inserts.single().objectText)
    }

    /** 换掉的动作得指着旧取值：「卖掉木弓」不能把「铁剑」作废掉。 */
    @Test
    fun aReplacementOfAnotherThingInTheSameClauseDoesNotTouchTheOldValue() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "盾牌", "我保留铁剑并卖掉木弓，买了盾牌")),
            )

        assertTrue(update.supersedeIds.isEmpty())
        assertEquals("盾牌", update.inserts.single().objectText)
    }

    /** 「我不会卖掉铁剑」也是不卖。 */
    @Test
    fun aRefusalToSellDoesNotTouchTheOldValue() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "盾牌", "我不会卖掉铁剑，只买了盾牌")),
            )

        assertTrue(update.supersedeIds.isEmpty())
    }

    /** 原话明确换掉了：这一条才作废。 */
    @Test
    fun explicitReplacementStillSupersedes() {
        val old = fact(1, "旅人", "owns", "铁剑")
        val update =
            FactLifecycle.integrate(
                listOf(old),
                listOf(fact(0, "旅人", "owns", "钢剑", "我把铁剑换成了钢剑")),
            )

        assertEquals(listOf(1L), update.supersedeIds)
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
