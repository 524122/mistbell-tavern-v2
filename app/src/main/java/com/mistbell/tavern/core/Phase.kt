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

    /** 主回复里的选项解析结果。不进提示词，只给回放数解析成功率。 */
    OPTIONS,
}
