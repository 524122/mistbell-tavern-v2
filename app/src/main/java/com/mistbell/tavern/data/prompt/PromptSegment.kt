package com.mistbell.tavern.data.prompt

import kotlinx.serialization.Serializable

/**
 * 提示词片段的种类。
 *
 * 溯源面板按它分组，用户一眼能看出"这次喂给模型的东西分别从哪来"。
 */
@Serializable
enum class SegmentKind {
    CHARACTER,
    SYSTEM,
    EXAMPLE,
    POST_HISTORY,
    HISTORY,
    USER,
    MEMORY,
    STATE,
    CHECK,
    WORLD_BOOK,
}

/**
 * 提示词里的一段，以及它的出处。
 *
 * label 是给人看的名字（"角色设定"），source 是具体来源（"角色卡：林岚"）。
 */
@Serializable
data class PromptSegment(
    val label: String,
    val source: String,
    val kind: SegmentKind,
    val text: String,
    val tokens: Int,
    /**
     * false = 命中了却没进提示词（例如被世界书预算挤掉）。
     *
     * 溯源里照样留一段：否则用户只会看到"这条没出现"，
     * 分不清是关键词没命中，还是被预算挤掉了。
     */
    val injected: Boolean = true,
)
