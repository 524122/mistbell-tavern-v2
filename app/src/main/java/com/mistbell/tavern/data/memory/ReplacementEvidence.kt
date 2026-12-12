package com.mistbell.tavern.data.memory

/**
 * 原话里有没有「换掉旧取值」的证据。
 *
 * 判不出来就不作废：误删一条正确的事实比让两条并存更糟，
 * 真要改口还有对照阶段（[FactLinks]）兜底。
 */
internal object ReplacementEvidence {
    /**
     * 换掉的动作是不是就指着这个旧取值。
     *
     * 关键词要紧挨着旧取值：「卖掉铁剑」「铁剑换成了钢剑」算；
     * 「我保留铁剑并卖掉木弓」不算——那卖掉的是木弓。
     * 关键词前面有否定说法也不算：「我没有卖掉铁剑」说的是不卖。
     */
    fun beside(
        raw: String,
        name: String,
    ): Boolean =
        raw.split(CLAUSE_BREAKS).any { clause ->
            clause.contains(name) && REPLACED.any { keyword -> clause.saysReplaced(name, keyword) }
        }

    /** 这一句里，关键词说的是不是这个旧取值，而且不是否定说法。 */
    private fun String.saysReplaced(
        name: String,
        keyword: String,
    ): Boolean {
        var at = indexOf(name)
        while (at >= 0) {
            val before = substring(0, at)
            val right = substring(at + name.length)
            // 关键词在旧取值前面：中文常见语序是「卖掉铁剑」「不再喜欢春雨」，
            // 同一句里就算它指着这个旧取值。
            // 关键词在旧取值后面：必须紧挨着（铁剑换成了钢剑）。
            // 不挨着就不能算：「保留铁剑并卖掉木弓」里卖掉的是木弓。
            val keyAt = before.lastIndexOf(keyword)
            val hits =
                (keyAt >= 0 && before.substring(0, keyAt).notNegating()) ||
                    (right.startsWith(keyword) && before.notNegating())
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

    /** 分句符：换掉的动作和旧取值必须在同一句里。 */
    private val CLAUSE_BREAKS = Regex("[，、。；！？\n,.;!?]")
}
