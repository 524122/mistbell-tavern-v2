package com.mistbell.tavern.data.prompt

/**
 * token 粗估。
 *
 * 不是一个真 tokenizer：真要精确就得引分词器依赖，而这里只需要"大致多少字"，
 * 用来给用户看上下文占用。汉字按 1 个 token、西文按 4 个字符 1 个 token 估。
 */
object TokenEstimator {
    fun estimate(text: String): Int {
        var cjk = 0
        var other = 0
        text.forEach { char ->
            if (char.code in CJK_START..CJK_END) cjk++ else other++
        }
        return cjk + (other + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
    }

    private const val CJK_START = 0x4E00
    private const val CJK_END = 0x9FFF
    private const val CHARS_PER_TOKEN = 4
}
