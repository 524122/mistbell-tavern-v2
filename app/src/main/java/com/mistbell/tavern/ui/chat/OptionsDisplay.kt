package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.story.ParsedOptions
import com.mistbell.tavern.data.story.StoryOptions

/**
 * 选项块没解析出来时，界面上怎么显示。
 *
 * 原文要留着：解析失败不丢字，模型写在块后面的正文照样看得见。
 * 但「```mistbell-options」这种标记给玩家看没有意义，换成一句说明，
 * 玩家知道自己看到的是原文。标记之外的内容一个字不动。
 */
internal fun optionsDisplay(
    content: String,
    parsed: ParsedOptions?,
): String {
    val at = brokenMarkerAt(content, parsed)
    return if (at < 0) content else content.substring(0, at) + NOTE + content.substring(at + StoryOptions.OPEN.length)
}

/** 没解析出来的选项块，标记在哪儿；没有这样的块就是 -1。 */
private fun brokenMarkerAt(
    content: String,
    parsed: ParsedOptions?,
): Int {
    if (parsed == null || !parsed.attempted || parsed.parsed) return -1
    return StoryOptions.markerAt(content)
}

private const val NOTE = "（这一轮的选项没解析出来，下面是原文）"
