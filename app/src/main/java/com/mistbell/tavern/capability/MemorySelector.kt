package com.mistbell.tavern.capability

import com.mistbell.tavern.data.prompt.TokenEstimator

/** 选择器交出来的两块正文。空表示这一块不注入。 */
data class MemoryBlocks(
    val facts: String?,
    val recall: String?,
)

/**
 * 记忆选择。
 *
 * 关键词命中最多 3 条，再按类型轮转，候选上限 24。
 * 正文含「已改为」或「不再」的同类型优先。预算是上下文的 25%，夹在 120 到 1200。
 * 被作废事实的来源楼不进原句召回；最近 40 条历史也不进。
 */
object MemorySelector {
    const val KEYWORD_CAP = 3
    const val CANDIDATE_CAP = 24
    const val RECALL_CAP = 3
    const val RECENT_EXCLUDE = 40
    const val BUDGET_PERCENT = 25
    const val BUDGET_MIN = 120
    const val BUDGET_MAX = 1200

    fun blocks(
        memory: MemoryPrompt,
        query: String,
        contextTokens: Int,
    ): MemoryBlocks {
        if (!memory.enabled) return MemoryBlocks(null, null)
        val budget = budgetOf(contextTokens)
        val factLines = ordered(memory.facts, query).map { lineOf(it) }
        val facts = fit("## 已知事实", factLines, budget)
        val used = facts?.let { TokenEstimator.estimate(it) } ?: 0
        val recallLines = recall(memory, query)
        val recall = fit("## 早先原句", recallLines, budget - used)
        return MemoryBlocks(facts, recall)
    }

    fun budgetOf(contextTokens: Int): Int {
        val percent = contextTokens.toLong() * BUDGET_PERCENT / PERCENT_BASE
        return percent.coerceIn(BUDGET_MIN.toLong(), BUDGET_MAX.toLong()).toInt()
    }

    private fun ordered(
        facts: List<KnownFact>,
        query: String,
    ): List<KnownFact> {
        val hits = facts.filter { matches(it, query) }.sortedWith(PREFER).take(KEYWORD_CAP)
        val used = hits.map { it.id }.toSet()
        val rotated = rotate(facts.filter { it.id !in used })
        return (hits + rotated).take(CANDIDATE_CAP)
    }

    private fun rotate(facts: List<KnownFact>): List<KnownFact> {
        val groups =
            facts
                .groupBy { it.type.ifBlank { OTHER } }
                .mapValues { (_, items) -> items.sortedWith(PREFER) }
        val types = groups.keys.sorted()
        val cursor = types.associateWith { 0 }.toMutableMap()
        val out = mutableListOf<KnownFact>()
        var progressed = true
        while (progressed && out.size < CANDIDATE_CAP) {
            progressed = false
            types.forEach { type -> takeNext(groups, cursor, type, out)?.let { progressed = true } }
        }
        return out
    }

    private fun takeNext(
        groups: Map<String, List<KnownFact>>,
        cursor: MutableMap<String, Int>,
        type: String,
        out: MutableList<KnownFact>,
    ): KnownFact? {
        val items = groups.getValue(type)
        val index = cursor.getValue(type)
        if (out.size >= CANDIDATE_CAP || index >= items.size) return null
        val next = items[index]
        cursor[type] = index + 1
        out += next
        return next
    }

    private fun recall(
        memory: MemoryPrompt,
        query: String,
    ): List<String> {
        return memory.recall
            .filter { it.messageId !in memory.excludedMessageIds }
            .filter { it.fromEnd >= RECENT_EXCLUDE }
            .filter { overlaps(it.text, query) }
            .take(RECALL_CAP)
            .map { it.text }
    }

    private fun fit(
        title: String,
        lines: List<String>,
        budget: Int,
    ): String? {
        var kept = lines
        while (kept.isNotEmpty()) {
            val text = title + "\n" + kept.joinToString("\n")
            if (TokenEstimator.estimate(text) <= budget) return text
            kept = kept.dropLast(1)
        }
        return null
    }

    private fun lineOf(fact: KnownFact): String {
        return fact.rawText.ifBlank { fact.subject + " " + fact.objectText }
    }

    private fun matches(
        fact: KnownFact,
        query: String,
    ): Boolean {
        val objectHit = fact.objectText.length >= MIN_KEY && query.contains(fact.objectText)
        val subjectHit = fact.subject.length >= MIN_KEY && query.contains(fact.subject)
        return objectHit || subjectHit
    }

    private fun overlaps(
        text: String,
        query: String,
    ): Boolean {
        if (query.length < MIN_KEY || text.length < MIN_KEY) return false
        val grams = query.windowed(MIN_KEY).toSet()
        return text.windowed(MIN_KEY).any { it in grams }
    }

    private val PREFER =
        compareBy<KnownFact> { fact ->
            !(fact.rawText.contains("已改为") || fact.rawText.contains("不再"))
        }.thenBy { it.id }

    private const val PERCENT_BASE = 100
    private const val MIN_KEY = 2
    private const val OTHER = "other"
}
