package com.mistbell.tavern.data.worldbook

import com.mistbell.tavern.data.interop.SelectiveLogic
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.prompt.TokenEstimator
import kotlin.random.Random

/**
 * 参与扫描的一条消息：说话人名字 + 文本。调用方按时间从旧到新排好。
 */
data class ScanMessage(
    val name: String = "",
    val text: String,
    /** 空字符串表示调用方没标角色。揭示按角色过滤时，这种消息不算玩家说的，也不算角色说的。 */
    val role: String = "",
)

/**
 * 一次触发的扫描输入。
 *
 * 扫描文本怎么攒由调用方定（取哪些消息、带不带名字），这里只按深度取最近几条。
 */
data class WorldBookScan(
    val messages: List<ScanMessage>,
    /** 酒馆 world_info_include_names，默认开：扫描文本带「名字: 」前缀，名字本身也能命中关键词。 */
    val includeNames: Boolean = true,
)

/**
 * 一条被触发的条目，以及它为什么被触发。
 *
 * matchedKeys 与 constant 会写进注入溯源：用户要能看出"这条是被哪个词带进来的"。
 */
data class WorldBookMatch(
    val entry: WorldBookEntry,
    /** 命中的主键；constant 条目不扫关键词，这里是空的。 */
    val matchedKeys: List<String>,
    val constant: Boolean,
    /** 条目内容的 token 粗估，预算按它扣。 */
    val tokens: Int,
)

/**
 * 世界书触发：按关键词从书里挑出这一轮该注入的条目。
 *
 * 只做基础档（对齐 FOUNDATION 里 world-info.js 的那几条）：主键与次键门控、constant、
 * 大小写与全字、正则键、概率、扫描深度。键的匹配在 [WorldBookKeys]，揭示走同一套。
 * @D、sticky、分组竞争、递归扫描都不做。
 */
object WorldBookMatcher {
    /** 酒馆 world_info_scan_depth 的默认值：只看最近两条消息。 */
    const val DEFAULT_SCAN_DEPTH = 2

    /**
     * 掷骰走注入的 [random]：默认真随机，测试里换成定值，概率语义才能回归。
     */
    fun match(
        book: WorldBook,
        scan: WorldBookScan,
        random: Random = Random.Default,
    ): List<WorldBookMatch> {
        return book.entries.mapNotNull { entry -> matchOne(book, entry, scan, random) }
    }

    private fun matchOne(
        book: WorldBook,
        entry: WorldBookEntry,
        scan: WorldBookScan,
        random: Random,
    ): WorldBookMatch? {
        val text = scanText(scan, depthOf(book, entry))
        val matchedKeys = if (entry.constant) emptyList() else hits(entry.keys, text, entry)
        val triggered = entry.constant || (matchedKeys.isNotEmpty() && gatePasses(entry, text))
        val usable = entry.enabled && entry.content.isNotBlank() && rolls(entry, random)
        return if (usable && triggered) {
            WorldBookMatch(entry, matchedKeys, entry.constant, TokenEstimator.estimate(entry.content))
        } else {
            null
        }
    }

    /**
     * 扫描文本：按深度取最近几条消息拼起来。
     *
     * 深度 ≤ 0 时一条都不扫（只有 constant 条目会触发）：酒馆对 0 的处理没核实，
     * 按"不扫"处理，宁可少注入也不凭空多注入。
     */
    private fun scanText(
        scan: WorldBookScan,
        depth: Int,
    ): String {
        val window = if (depth > 0) scan.messages.takeLast(depth) else emptyList()
        return window.joinToString("\n") { message ->
            val name = if (scan.includeNames) message.name else ""
            if (name.isBlank()) message.text else name + ": " + message.text
        }
    }

    /** 深度优先级：条目 scanDepth > 书级 scan_depth > 全局默认。 */
    private fun depthOf(
        book: WorldBook,
        entry: WorldBookEntry,
    ): Int {
        return entry.scanDepth ?: book.scanDepth ?: DEFAULT_SCAN_DEPTH
    }

    /** 概率：useProbability 关掉就不掷骰恒触发。nextDouble 落在 [0,1)，所以 0 永不触发、1 必定触发。 */
    private fun rolls(
        entry: WorldBookEntry,
        random: Random,
    ): Boolean {
        return !entry.useProbability || random.nextDouble() < entry.probability
    }

    /**
     * 次键门控。
     *
     * 只在真的给了次键时才生效：老卡的 keysecondary 常是空串，而 selective 默认 true，
     * 不跳过会把这些条目全部判死。
     */
    private fun gatePasses(
        entry: WorldBookEntry,
        text: String,
    ): Boolean {
        if (!entry.selective || entry.secondaryKeys.isEmpty()) return true
        val total = entry.secondaryKeys.count { it.isNotBlank() }
        val hitCount = hits(entry.secondaryKeys, text, entry).size
        return when (entry.selectiveLogic) {
            SelectiveLogic.AND_ANY -> hitCount > 0
            SelectiveLogic.NOT_ALL -> hitCount < total
            SelectiveLogic.NOT_ANY -> hitCount == 0
            SelectiveLogic.AND_ALL -> hitCount == total
        }
    }

    /** 命中的键。空键直接跳过：解析阶段滤过一次，这里防的是手工构造或将来编辑界面写进来的空键。 */
    private fun hits(
        keys: List<String>,
        text: String,
        entry: WorldBookEntry,
    ): List<String> {
        return keys.filter { key ->
            key.isNotBlank() &&
                WorldBookKeys.matches(
                    key,
                    text,
                    entry.caseSensitive == true,
                    entry.matchWholeWords == true,
                )
        }
    }
}
