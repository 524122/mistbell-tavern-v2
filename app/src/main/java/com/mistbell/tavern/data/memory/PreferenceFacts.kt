package com.mistbell.tavern.data.memory

/**
 * 偏好类事实的冲突规则。
 *
 * 否定关系与自己喜欢的同一对象冲突；取消偏好只清理同一偏好类别、同一主体、
 * 且仍在活跃路径上的旧偏好，避免把喝茶/吃花生或另一分支的季节喜好一并作废。
 * 整类取消要点明类别，旧条按取值归类，避免把「冬天喜欢喝茶」中的时间认成偏好对象。
 * 锁定的旧条不在这里处理，[FactLifecycle] 的 victims 仍按 ACTIVE 过滤。
 */
internal object PreferenceFacts {
    private val OPPOSITES = mapOf("dislikes" to "likes", "likes" to "dislikes")
    private val PREFERENCE_RELATIONS = setOf("likes", "dislikes", "prefers")
    private val UNSCOPED_CANCELLATION = Regex("取消(?:了)?偏好|没有(?:特别的)?偏好")
    private const val END_CLAUSE = "(?=(?:了|过)?(?:[\\s，。！？；、,.!?;（）()]|$))"

    private enum class Category(
        names: String,
        items: String,
    ) {
        SEASON("季节", "(?:春|夏|秋|冬)(?:天|季|雨|雪|风|日)"),
        DRINK("饮品|饮料", "(?:茶|咖啡|酒|果汁|豆浆|汽水|可乐|牛奶)$"),
        FOOD("食物|食品", "花生|米饭|面条|零食|糖|菜|水果|甜品|春卷|秋葵|冬瓜"),
        ANIMAL("动物|宠物", "猫|狗|鸟|鱼|兔"),
        COLOR("颜色", "[红蓝绿黄紫黑白粉灰橙]色"),
        MUSIC("音乐|歌曲|乐器", "钢琴|吉他"),
        ;

        val label = Regex(names)
        val item = Regex("(?:$names)|$items")
        val cancellation =
            Regex(
                "(?:什么|任何|所有)(?:一种|一类)?(?:$names)(?:都|也)(?:不再喜欢|不喜欢)$END_CLAUSE|" +
                    "(?:不再喜欢|不喜欢)任何(?:一种|一类)?(?:$names)$END_CLAUSE|" +
                    "没有(?:特别)?喜欢的(?:$names)$END_CLAUSE|" +
                    "取消(?:了)?(?:对(?:$names)的|(?:$names))偏好$END_CLAUSE|" +
                    "对(?:$names)没有(?:特别的)?偏好$END_CLAUSE",
            )
    }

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

    fun cancellationVictims(
        live: List<MemoryFact>,
        fact: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): List<MemoryFact>? {
        val category = cancellationOf(fact) ?: return null
        return live.filter { item ->
            item.status == FactStatus.ACTIVE &&
                inScope(item, activeMessageIds) &&
                item.subject.trim() == fact.subject.trim() &&
                preferenceRelation(item.relation) &&
                categoryOf(item) == category
        }
    }

    private fun categoryOf(fact: MemoryFact): Category? =
        cancellationOf(fact) ?: Category.entries.singleOrNull { it.item.containsMatchIn(fact.objectText) }

    private fun cancellationOf(fact: MemoryFact): Category? {
        if (!preferenceRelation(fact.relation)) return null
        val value = fact.objectText
        val fromValue = Category.entries.filter { it.cancellation.containsMatchIn(value) }
        // 原话只补充抽取时省掉的类别，避免同一句里的取消声明挂到另一条具体偏好上。
        val candidates =
            fromValue.ifEmpty {
                Category.entries.filter {
                    (it.label.matches(value) || UNSCOPED_CANCELLATION.matches(value)) &&
                        it.cancellation.containsMatchIn(fact.rawText)
                }
            }
        return candidates.singleOrNull()
    }

    private fun inScope(
        item: MemoryFact,
        activeMessageIds: Set<Long>?,
    ): Boolean = activeMessageIds == null || BranchFacts.keeps(item.sourceMessageId, activeMessageIds)

    private fun preferenceRelation(relation: String): Boolean {
        return relation in PREFERENCE_RELATIONS || relation.contains("preference")
    }
}
