package com.mistbell.tavern.data.memory

/**
 * 事实作废规则。
 *
 * 单值关系：同一主体、同一关系、取值变了，作废没锁定的旧条。
 * 多值关系默认并存，只有新正文点名旧取值、短称呼互相包含、或指示词且只对上一条时，才作废那一条。
 * other 没有键，不去碰旧条。取值相同视为重述，不再插第二条。
 */
object FactLifecycle {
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

    fun integrate(
        existing: List<MemoryFact>,
        incoming: List<MemoryFact>,
    ): FactUpdate = integrate(existing, incoming, null)

    fun integrate(
        existing: List<MemoryFact>,
        incoming: List<MemoryFact>,
        activeMessageIds: Set<Long>?,
    ): FactUpdate {
        val live = existing.map { it.copy() }.toMutableList()
        incoming.forEach { absorb(live, it, activeMessageIds) }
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
        activeMessageIds: Set<Long>?,
    ) {
        val duplicate = duplicate(live, fact, activeMessageIds)
        val victims =
            if (duplicate && fact.relation in multiValue) {
                // 多值重述不再清点名旧值，但解锁后重新出现的相反偏好仍要冲突掉。
                PreferenceFacts.opposite(live, fact, activeMessageIds)
            } else {
                victims(live, fact, activeMessageIds).filterNot { duplicate && sameRow(it, fact) }
            }
        if (!duplicate) live += fact
        victims.forEach { victim ->
            val index = live.indexOf(victim)
            if (index >= 0) live[index] = live[index].copy(status = FactStatus.SUPERSEDED)
        }
    }

    private fun duplicate(
        live: List<MemoryFact>,
        fact: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): Boolean {
        return live.any { item ->
            item.status != FactStatus.SUPERSEDED &&
                inScope(item, activeMessageIds) &&
                sameKey(item, fact) &&
                item.objectText == fact.objectText
        }
    }

    private fun sameRow(
        item: MemoryFact,
        fact: MemoryFact,
    ): Boolean = sameKey(item, fact) && item.objectText == fact.objectText

    private fun victims(
        live: List<MemoryFact>,
        fact: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): List<MemoryFact> {
        if (PreferenceFacts.cancels(fact)) return PreferenceFacts.rows(live, fact, activeMessageIds)
        val keyed = fact.relation.isNotBlank() && fact.relation != OTHER
        val open =
            if (!keyed) {
                emptyList()
            } else {
                live.filter { item ->
                    item.status == FactStatus.ACTIVE &&
                        inScope(item, activeMessageIds) &&
                        sameKey(item, fact) &&
                        item.objectText != fact.objectText
                }
            }
        val opposite = PreferenceFacts.opposite(live, fact, activeMessageIds)
        return when {
            !keyed -> opposite
            fact.relation in multiValue -> open.filter { named(fact, it, open.size) } + opposite
            else -> open + opposite
        }
    }

    private fun named(
        fact: MemoryFact,
        old: MemoryFact,
        openCount: Int,
    ): Boolean {
        val objectText = old.objectText
        val mentioned =
            objectText.length >= MIN_NAME &&
                (fact.rawText.contains(objectText) || fact.objectText.contains(objectText))
        val short =
            objectText.length in 1..SHORT_NAME &&
                fact.objectText.length in 1..SHORT_NAME &&
                (fact.objectText.contains(objectText) || objectText.contains(fact.objectText))
        val pointed = openCount == 1 && (fact.rawText.contains("那") || fact.rawText.contains("这"))
        return objectText.isNotEmpty() && (mentioned || short || pointed)
    }

    private fun sameKey(
        left: MemoryFact,
        right: MemoryFact,
    ): Boolean {
        return left.subject.trim() == right.subject.trim() && left.relation.trim() == right.relation.trim()
    }

    private fun inScope(
        item: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): Boolean = activeMessageIds == null || BranchFacts.keeps(item.sourceMessageId, activeMessageIds)

    private const val OTHER = "other"
    private const val MIN_NAME = 2
    private const val SHORT_NAME = 4
}
