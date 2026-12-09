package com.mistbell.tavern.data.memory

/**
 * 抽取之后的短对照。
 *
 * 编号必须落在列表里，新条是这次抽出的，旧条已落库、没被锁、取值不同，才作废。
 * 格式不对就返回空，调用方不动旧记忆。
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
                old.objectText != fresh.objectText
        return if (usable) old?.id else null
    }
}
