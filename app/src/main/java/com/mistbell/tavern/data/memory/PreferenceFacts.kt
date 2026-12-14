package com.mistbell.tavern.data.memory

/**
 * 偏好类事实的冲突规则。
 *
 * 否定关系与自己喜欢的同一对象冲突；取消偏好清掉同主体仍有效的偏好类事实。
 * 锁定的旧条不在这里处理，[FactLifecycle] 的 victims 仍按 ACTIVE 过滤。
 */
internal object PreferenceFacts {
    private val OPPOSITES = mapOf("dislikes" to "likes", "likes" to "dislikes")
    private val PREFERENCE_RELATIONS = setOf("likes", "dislikes", "prefers")
    private val CANCEL_MARKERS =
        listOf("取消", "不喜欢任何", "没有喜欢的", "没有特别喜欢的", "什么季节都不喜欢", "没有偏好")

    fun opposite(
        live: List<MemoryFact>,
        fact: MemoryFact,
    ): List<MemoryFact> {
        val oldRelation = OPPOSITES[fact.relation] ?: return emptyList()
        return live.filter { item ->
            item.status == FactStatus.ACTIVE &&
                item.subject.trim() == fact.subject.trim() &&
                item.relation == oldRelation &&
                item.objectText == fact.objectText
        }
    }

    fun cancels(fact: MemoryFact): Boolean {
        if (!preferenceRelation(fact.relation)) return false
        val text = fact.rawText + " " + fact.objectText
        return CANCEL_MARKERS.any { text.contains(it) }
    }

    fun rows(
        live: List<MemoryFact>,
        subject: String,
    ): List<MemoryFact> =
        live.filter { item ->
            item.status == FactStatus.ACTIVE &&
                item.subject.trim() == subject.trim() &&
                preferenceRelation(item.relation)
        }

    private fun preferenceRelation(relation: String): Boolean {
        return relation in PREFERENCE_RELATIONS || relation.contains("preference")
    }
}
