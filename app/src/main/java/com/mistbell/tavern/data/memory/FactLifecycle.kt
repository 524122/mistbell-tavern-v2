package com.mistbell.tavern.data.memory

/**
 * 事实作废规则。
 *
 * 关系词由模型自由生成，先归一到规范名再比键：owns 和 has_item 是同一件事，
 * 不归一的话同一条事实会换着名字重复入库。
 * 单值关系：同一主体、同一关系、取值变了，作废没锁定的旧条。
 * 多值关系默认并存，只有新正文明确换掉旧取值时才作废那一条。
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

    /** other 和空没有键：对照阶段不能拿它们当「改口」，抽取阶段也不碰旧条。 */
    fun hasKey(relation: String): Boolean {
        val key = canonical(relation)
        return key.isNotBlank() && key != OTHER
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
        if (!hasKey(fact.relation)) return emptyList()
        val relation = canonical(fact.relation)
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
     * 多值关系只在原话明确换掉旧取值时作废那一条。
     *
     * 只点名不够：「我保留铁剑，又买了盾牌」点名了铁剑，却是要留着它。
     * 新取值包含旧取值（铁剑 → 铁剑鞘）也不算，那是另一件东西。
     * 「这」「那」这类指示词和单字短名同样不算：只有一个旧值时，
     * 「我还拥有这面盾」会把「铁剑」作废掉。
     * 判不出来就并存：误删一条正确的事实比让两条并存更糟，真要改口还有对照阶段兜底。
     */
    private fun named(
        fact: MemoryFact,
        old: MemoryFact,
    ): Boolean {
        val objectText = old.objectText
        val longEnough = objectText.length >= MIN_NAME
        val anotherThing = fact.objectText.contains(objectText)
        val replaced = replacedBeside(fact.rawText, objectText)
        return longEnough && !anotherThing && replaced
    }

    /**
     * 旧取值所在的那一句里有没有「换掉」的说法。
     *
     * 换掉的动作得指着这个旧取值才算：「我保留铁剑，卖掉木弓，买了盾牌」里
     * 卖掉的是木弓，铁剑是要留着的。按分句符把原话切成一句一句，只看同一句。
     */
    private fun replacedBeside(
        raw: String,
        name: String,
    ): Boolean =
        raw.split(CLAUSE_BREAKS).any { clause ->
            clause.contains(name) && REPLACED.any { keyword -> clause.beside(name, keyword) }
        }

    /**
     * 换掉的动作是不是就指着这个旧取值。
     *
     * 关键词要紧挨着旧取值：「卖掉铁剑」「铁剑换成了钢剑」算；
     * 「我保留铁剑并卖掉木弓」不算——那卖掉的是木弓。
     * 关键词前面有否定说法也不算：「我没有卖掉铁剑」说的是不卖。
     */
    private fun String.beside(
        name: String,
        keyword: String,
    ): Boolean {
        var at = indexOf(name)
        while (at >= 0) {
            val before = substring(0, at)
            val right = substring(at + name.length)
            val hits =
                (right.startsWith(keyword) && before.notNegating()) ||
                    (before.endsWith(keyword) && before.dropLast(keyword.length).notNegating())
            if (hits) return true
            at = indexOf(name, at + 1)
        }
        return false
    }

    /** 这段话里有没有否定说法。 */
    private fun String.notNegating(): Boolean = NEGATED.none { contains(it) }

    /**
     * 原话里表示「换掉了」的说法。
     *
     * 漏掉一个说法只是多留一条旧事实，对照阶段还能补；误判一次就把还在的东西作废了。
     */
    private val REPLACED =
        listOf(
            "不再",
            "改为",
            "改成",
            "换成",
            "换下",
            "换掉",
            "换了",
            "丢了",
            "卖掉",
            "卖了",
            "送人",
            "送给",
            "扔了",
            "扔掉",
            "失去",
            "没了",
            "离开",
            "戒了",
            "作废",
            "不要了",
            "不喜欢",
        )

    /** 分句符：换掉的动作和旧取值必须在同一句里。 */
    private val CLAUSE_BREAKS = Regex("[，、。；！？\n,.;!?]")

    /** 否定说法：出现在「换掉」之前就不算换掉。 */
    private val NEGATED =
        listOf(
            "没有",
            "不会",
            "不能",
            "不想",
            "不愿",
            "没",
            "未",
            "并不",
            "并未",
            "尚未",
            "还没",
            "从未",
            "不曾",
        )

    private const val OTHER = "other"
    private const val MIN_NAME = 2
}
