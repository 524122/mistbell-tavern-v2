package com.mistbell.tavern.data.memory

/**
 * 事实作废规则。
 *
 * 关系词由模型自由生成，先归一到规范名再比键：owns 和 has_item 是同一件事，
 * 不归一的话同一条事实会换着名字重复入库。
 * 单值关系：同一主体、同一关系、取值变了，作废没锁定的旧条。
 * 多值关系默认并存，只有新正文点名旧取值时才作废那一条。
 * 没登记的关系不知道基数，只去重、不作废：误删一条正确的事实比让两条并存更糟，
 * 真要改口还有对照阶段（[FactLinks]）兜底。
 * other 没有键，不去碰旧条。取值相同视为重述，不再插第二条。
 */
object FactLifecycle {
    /** 多值关系的规范名。比较前先走 [canonical]。 */
    val multiValue: Set<String> =
        setOf(
            "owns",
            "likes",
            "dislikes",
            "prefers",
            "has",
            "keeps",
            "plans",
            "witnessed",
            "collects",
            "told_user",
            "has_item",
            "promised",
            "confirmed",
            "located_at",
        )

    /** 同一主体只留最新一条的关系。没登记的关系按未知处理，不自动替换。 */
    val singleValue: Set<String> =
        setOf(
            "works_at",
            "lives_in",
            "name",
            "age",
            "gender",
            "birthday",
            "occupation",
            "hometown",
            "nationality",
            "marital_status",
        )

    private val aliases: Map<String, String> =
        mapOf(
            "has_item" to "owns",
            "possesses" to "owns",
            "has" to "owns",
            "work_at" to "works_at",
            "employed_at" to "works_at",
            "live_in" to "lives_in",
            "resides_in" to "lives_in",
            "like" to "likes",
            "dislike" to "dislikes",
            "prefer" to "prefers",
            "plan" to "plans",
        )

    /** 关系词归一：只用于比键和判基数，存进库的关系词不改。 */
    fun canonical(relation: String): String {
        val key = relation.trim().lowercase()
        return aliases[key] ?: key
    }

    /** 同一主体、同一关系（归一后）。对照阶段也用它挡住跨主体、跨关系的作废。 */
    fun sameKey(
        left: MemoryFact,
        right: MemoryFact,
    ): Boolean = left.subject.trim() == right.subject.trim() && canonical(left.relation) == canonical(right.relation)

    fun integrate(
        existing: List<MemoryFact>,
        incoming: List<MemoryFact>,
    ): FactUpdate {
        val live = existing.map { it.copy() }.toMutableList()
        incoming.forEach { absorb(live, it) }
        val supersede =
            live.filter { fact ->
                fact.id != 0L &&
                    fact.status == FactStatus.SUPERSEDED &&
                    existing.any { it.id == fact.id && it.status != FactStatus.SUPERSEDED }
            }.map { it.id }
        return FactUpdate(supersede, live.filter { it.id == 0L })
    }

    private fun absorb(
        live: MutableList<MemoryFact>,
        fact: MemoryFact,
    ) {
        if (duplicate(live, fact)) return
        victims(live, fact).forEach { victim ->
            val index = live.indexOf(victim)
            if (index >= 0) live[index] = live[index].copy(status = FactStatus.SUPERSEDED)
        }
        live += fact
    }

    private fun duplicate(
        live: List<MemoryFact>,
        fact: MemoryFact,
    ): Boolean {
        return live.any { item ->
            item.status != FactStatus.SUPERSEDED &&
                sameKey(item, fact) &&
                item.objectText == fact.objectText
        }
    }

    private fun victims(
        live: List<MemoryFact>,
        fact: MemoryFact,
    ): List<MemoryFact> {
        val relation = canonical(fact.relation)
        if (relation.isBlank() || relation == OTHER) return emptyList()
        val open =
            live.filter { item ->
                item.status == FactStatus.ACTIVE && sameKey(item, fact) && item.objectText != fact.objectText
            }
        return when {
            relation in multiValue -> open.filter { named(fact, it) }
            relation in singleValue -> open
            else -> emptyList()
        }
    }

    /**
     * 多值关系只在点名旧取值时作废那一条。
     *
     * 「这」「那」这类指示词和短名互相包含都不算点名：只有一个旧值时，
     * 「我还拥有这面盾」会把「铁剑」作废掉。
     */
    private fun named(
        fact: MemoryFact,
        old: MemoryFact,
    ): Boolean {
        val objectText = old.objectText
        return objectText.length >= MIN_NAME &&
            (fact.rawText.contains(objectText) || fact.objectText.contains(objectText))
    }

    private const val OTHER = "other"
    private const val MIN_NAME = 2
}
