package com.mistbell.tavern.data.memory

/**
 * 抽取之后的短对照。
 *
 * 编号必须落在列表里，新条是这次抽出的，旧条已落库、没被锁、取值不同，
 * 而且同主体同关系，才作废。跨主体、跨关系的对照是模型看错了编号，
 * 照做会把不相干的事实作废掉。other 和空没有键：两条都退回 other 的事实不构成改口，
 * 模型连错编号也不能把旧条作废。格式不对就返回空，调用方不动旧记忆。
 */
object FactLinks {
    fun supersedeIds(
        indexed: List<MemoryFact>,
        raw: String,
    ): List<Long> {
        return ExtractParser.links(raw).mapNotNull { (freshIndex, oldIndex) ->
            idOf(indexed.getOrNull(freshIndex), indexed.getOrNull(oldIndex))
        }.distinct()
    }

    private fun idOf(
        fresh: MemoryFact?,
        old: MemoryFact?,
    ): Long? {
        val usable =
            fresh != null &&
                old != null &&
                fresh.id == 0L &&
                old.id != 0L &&
                old.status != FactStatus.LOCKED &&
                old.objectText != fresh.objectText &&
                FactLifecycle.hasKey(fresh.relation) &&
                FactLifecycle.hasKey(old.relation) &&
                FactLifecycle.sameKey(fresh, old)
        return if (usable) old?.id else null
    }
}
