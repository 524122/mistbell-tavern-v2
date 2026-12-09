package com.mistbell.tavern.data.worldbook

/**
 * 世界书的键怎么命中一段文本。
 *
 * 触发和揭示用同一套规则：正则键、字面量、大小写、全字。
 * 两处各写一份的话，揭示词和触发词会慢慢对不上。
 */
internal object WorldBookKeys {
    /** 正则键 flags 到 JVM 选项的映射；g 对「是否命中」没有影响，认下但不管。 */
    private val FLAG_OPTIONS =
        mapOf(
            'i' to RegexOption.IGNORE_CASE,
            'm' to RegexOption.MULTILINE,
            's' to RegexOption.DOT_MATCHES_ALL,
        )

    /** 认得的 flag；不在这里的（u / y / v / d）在 JVM 上没有等价语义，整条键按字面量处理。 */
    private val SUPPORTED_FLAGS = FLAG_OPTIONS.keys + 'g'

    fun matches(
        key: String,
        text: String,
        caseSensitive: Boolean,
        wholeWords: Boolean,
    ): Boolean {
        val regex = regexKeyOf(key)
        if (regex != null) return regex.containsMatchIn(text)
        return literalMatches(key, text, caseSensitive, wholeWords)
    }

    /**
     * 解析正则键 /pattern/flags；认不出来或编译失败就返回 null，调用方退回字面量匹配。
     *
     * flags 只认 i / m / s 三个语义明确的；g 对「是否命中」没有影响，认下但不管。
     * 缺右斜杠的写法（如 /abc）不算正则键，同样退回字面量。
     * 其余（u / y / v / d）在 JVM 上没有等价语义，按字面量处理——宁可少触发，也不猜。
     */
    private fun regexKeyOf(key: String): Regex? {
        val end = key.lastIndexOf('/')
        val isRegexKey = key.startsWith("/") && end > 1
        val flags = if (isRegexKey) key.substring(end + 1) else ""
        val options = flags.mapNotNull { FLAG_OPTIONS[it] }.toSet()
        val supported = isRegexKey && flags.all { it in SUPPORTED_FLAGS }
        return if (supported) runCatching { Regex(key.substring(1, end), options) }.getOrNull() else null
    }

    /**
     * 字面量键。
     *
     * 全字开关只对单词键生效（FOUNDATION：全字匹配仅单词 key 走 (?:^|\W) 边界）；
     * 带空格的短语键仍按子串匹配，否则「旧书店 的规矩」这类键永远匹配不上。
     */
    private fun literalMatches(
        key: String,
        text: String,
        caseSensitive: Boolean,
        wholeWords: Boolean,
    ): Boolean {
        val wholeWord = wholeWords && key.none { it.isWhitespace() }
        if (!wholeWord) return text.contains(key, ignoreCase = !caseSensitive)
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val pattern = "(?:^|\\W)" + Regex.escape(key) + "(?:$|\\W)"
        return Regex(pattern, options).containsMatchIn(text)
    }
}
