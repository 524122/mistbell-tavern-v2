package com.mistbell.tavern.capability

/**
 * 原句召回的候选。fromEnd 为 0 的是历史里最新的一条。
 *
 * 最近的楼不进召回，避免刚说过的话再贴一遍。
 */
object RecallLines {
    fun from(lines: List<HistoryLine>): List<RecallCandidate> {
        val last = lines.lastIndex
        if (last < 0) return emptyList()
        return lines.mapIndexed { index, line ->
            RecallCandidate(messageId = line.id, text = line.text, fromEnd = last - index)
        }
    }
}
