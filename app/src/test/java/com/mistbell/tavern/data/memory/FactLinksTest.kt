package com.mistbell.tavern.data.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 对照只作废同主体、同关系、取值不同的旧条。 */
class FactLinksTest {
    @Test
    fun sameSubjectAndRelationSupersedes() {
        val indexed = listOf(fresh("旅人", "works_at", "茶馆"), old(1, "旅人", "works_at", "书店"))

        assertEquals(listOf(1L), FactLinks.supersedeIds(indexed, link(0, 1)))
    }

    @Test
    fun differentRelationIsIgnored() {
        val indexed = listOf(fresh("旅人", "works_at", "茶馆"), old(1, "旅人", "lives_in", "书店"))

        assertTrue(FactLinks.supersedeIds(indexed, link(0, 1)).isEmpty())
    }

    @Test
    fun differentSubjectIsIgnored() {
        val indexed = listOf(fresh("旅人", "works_at", "茶馆"), old(1, "店员", "works_at", "书店"))

        assertTrue(FactLinks.supersedeIds(indexed, link(0, 1)).isEmpty())
    }

    @Test
    fun aliasRelationStillCounts() {
        val indexed = listOf(fresh("旅人", "has_item", "盾"), old(1, "旅人", "owns", "铁剑"))

        assertEquals(listOf(1L), FactLinks.supersedeIds(indexed, link(0, 1)))
    }

    @Test
    fun lockedOrSameValueIsIgnored() {
        val locked = listOf(fresh("旅人", "works_at", "茶馆"), old(1, "旅人", "works_at", "书店", FactStatus.LOCKED))
        val same = listOf(fresh("旅人", "works_at", "书店"), old(1, "旅人", "works_at", "书店"))

        assertTrue(FactLinks.supersedeIds(locked, link(0, 1)).isEmpty())
        assertTrue(FactLinks.supersedeIds(same, link(0, 1)).isEmpty())
    }

    @Test
    fun indexOutsideTheListIsIgnored() {
        val indexed = listOf(fresh("旅人", "works_at", "茶馆"), old(1, "旅人", "works_at", "书店"))

        assertTrue(FactLinks.supersedeIds(indexed, link(0, 5)).isEmpty())
        assertTrue(FactLinks.supersedeIds(indexed, link(3, 1)).isEmpty())
    }

    /** other 没有键：两条都退回 other 的事实不构成改口，模型连错编号也不能作废旧条。 */
    @Test
    fun otherRelationIsNotAKey() {
        val indexed = listOf(fresh("旅人", "other", "茶馆"), old(1, "旅人", "other", "书店"))

        assertTrue(FactLinks.supersedeIds(indexed, link(0, 1)).isEmpty())
    }

    @Test
    fun blankRelationIsNotAKey() {
        val indexed = listOf(fresh("旅人", "", "茶馆"), old(1, "旅人", "", "书店"))

        assertTrue(FactLinks.supersedeIds(indexed, link(0, 1)).isEmpty())
    }

    private fun link(
        freshIndex: Int,
        oldIndex: Int,
    ): String = """{"links":[{"new":$freshIndex,"replaces":$oldIndex}]}"""

    private fun fresh(
        subject: String,
        relation: String,
        objectText: String,
    ): MemoryFact = fact(0L, subject, relation, objectText, FactStatus.ACTIVE)

    private fun old(
        id: Long,
        subject: String,
        relation: String,
        objectText: String,
        status: FactStatus = FactStatus.ACTIVE,
    ): MemoryFact = fact(id, subject, relation, objectText, status)

    private fun fact(
        id: Long,
        subject: String,
        relation: String,
        objectText: String,
        status: FactStatus,
    ): MemoryFact =
        MemoryFact(
            id = id,
            subject = subject,
            relation = relation,
            objectText = objectText,
            type = relation,
            status = status,
            sourceMessageId = null,
            rawText = subject + relation + objectText,
            importance = 1.0,
        )
}
