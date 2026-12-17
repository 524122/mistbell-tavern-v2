package com.mistbell.tavern.capability.scene

/**
 * 一次场景转换请求。
 *
 * 确认与落库都由宿主在事务里完成；这里只描述意图，任何模型输出、卡字段或自由输入都不构造它。
 */
data class SceneTransitionWrite(
    val conversationId: Long,
    val toScene: String,
    val now: Long,
    val expectedFrom: String? = null,
    val actionId: String? = null,
    val anchorMessageId: Long? = null,
)

sealed class SceneTransitionResult {
    data class Applied(
        val fromScene: String,
        val toScene: String,
    ) : SceneTransitionResult()

    data class Rejected(
        val reason: String,
    ) : SceneTransitionResult()
}
