package com.mistbell.tavern.data.memory

/**
 * 偏好类事实的冲突规则。
 *
 * 否定关系与自己喜欢的同一对象冲突；取消偏好只清理同一偏好类别、同一主体、
 * 且仍在活跃路径上的旧偏好，避免把喝茶/吃花生或另一分支的季节喜好一并作废。
 * 类别用带上下文的模式匹配，避免把「春卷」「秋葵」「冬瓜茶」认成季节。
 * 锁定的旧条不在这里处理，[FactLifecycle] 的 victims 仍按 ACTIVE 过滤。
 */
internal object PreferenceFacts {
    private val OPPOSITES = mapOf("dislikes" to "likes", "likes" to "dislikes")
    private val PREFERENCE_RELATIONS = setOf("likes", "dislikes", "prefers")
    private val CANCEL_MARKERS =
        listOf("取消", "不喜欢任何", "没有喜欢的", "没有特别喜欢的", "都不喜欢", "没有偏好")
    private val CATEGORY_PATTERNS =
        mapOf(
            "season" to Regex("季节|(?:春|夏|秋|冬)(?:天|季|雨|雪|风|日)"),
            "drink" to
                Regex(
                    "喝茶|茶水|茶叶|红茶|绿茶|花茶|奶茶|果茶|茶饮|泡茶|品茶|" +
                        "(?:茶|咖啡|酒|饮料|果汁|豆浆|汽水|可乐|牛奶)(?:[，。.!！？?、\\s）)]|$)",
                ),
            "food" to Regex("吃|食物|花生|米饭|面条|零食|糖|菜|水果|甜品|口味"),
            "animal" to Regex("动物|宠物|猫|狗|鸟|鱼|兔"),
            "color" to Regex("颜色|红色|蓝色|绿色|黄色|紫色|黑色|白色|粉色|灰色|橙色"),
            "music" to Regex("音乐|听歌|歌曲|唱歌|乐器|钢琴|吉他"),
        )

    fun opposite(
        live: List<MemoryFact>,
        fact: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): List<MemoryFact> {
        val oldRelation = OPPOSITES[fact.relation] ?: return emptyList()
        return live.filter { item ->
            item.status == FactStatus.ACTIVE &&
                inScope(item, activeMessageIds) &&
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
        fact: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): List<MemoryFact> {
        val categories = categoriesOf(fact.rawText + " " + fact.objectText)
        if (categories.isEmpty()) return emptyList()
        return live.filter { item ->
            item.status == FactStatus.ACTIVE &&
                inScope(item, activeMessageIds) &&
                item.subject.trim() == fact.subject.trim() &&
                preferenceRelation(item.relation) &&
                categoriesOf(item.rawText + " " + item.objectText).any { it in categories }
        }
    }

    private fun categoriesOf(text: String): Set<String> {
        return CATEGORY_PATTERNS.filterValues { pattern -> pattern.containsMatchIn(text) }.keys
    }

    private fun inScope(
        item: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): Boolean = activeMessageIds == null || BranchFacts.keeps(item.sourceMessageId, activeMessageIds)

    private fun preferenceRelation(relation: String): Boolean {
        return relation in PREFERENCE_RELATIONS || relation.contains("preference")
    }
}
