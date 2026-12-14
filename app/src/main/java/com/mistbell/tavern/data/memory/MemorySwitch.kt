package com.mistbell.tavern.data.memory

/**
 * 会话要不要使用记忆。
 *
 * 只有显式打开才注入，也才排后台抽取。关掉的会话、以及迁移后开关仍为空的旧会话，
 * 都不该再把对话发给模型。
 */
object MemorySwitch {
    fun on(enabled: Boolean?): Boolean = enabled == true
}
