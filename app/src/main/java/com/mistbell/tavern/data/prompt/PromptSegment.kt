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
)
