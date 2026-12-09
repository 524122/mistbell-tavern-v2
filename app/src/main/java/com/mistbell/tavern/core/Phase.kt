package com.mistbell.tavern.core

import kotlinx.serialization.Serializable

/**
 * 一次回合里的一次模型调用。
 *
 * 每次调用一份账本。抽取和对照分开，改了哪段提示词，对应阶段的摘要会对不上。
 */
@Serializable
enum class Phase {
    MAIN,
    EXTRACT,
    LINK,
}
