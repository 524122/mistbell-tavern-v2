package com.mistbell.tavern.core

/**
 * 提示词席位。序号留出间隔，加一个位置只加一行。
 *
 * 记忆插在示例和历史之间：上下文把早期消息截掉之后，已知事实仍在历史前面。
 */
private const val ORDER_BEFORE_CHAR = 10
private const val ORDER_CHARACTER = 20
private const val ORDER_AFTER_CHAR = 30
private const val ORDER_SYSTEM = 40
private const val ORDER_EXAMPLE = 60
private const val ORDER_STATE = 70
private const val ORDER_CHECK = 72
private const val ORDER_MEMORY = 75
private const val ORDER_HISTORY = 80
private const val ORDER_POST_HISTORY = 90
private const val ORDER_INPUT = 110

enum class Slot(
    val order: Int,
) {
    BEFORE_CHAR(ORDER_BEFORE_CHAR),
    CHARACTER(ORDER_CHARACTER),
    AFTER_CHAR(ORDER_AFTER_CHAR),
    SYSTEM(ORDER_SYSTEM),
    EXAMPLE(ORDER_EXAMPLE),
    STATE(ORDER_STATE),
    CHECK(ORDER_CHECK),
    MEMORY(ORDER_MEMORY),
    HISTORY(ORDER_HISTORY),
    POST_HISTORY(ORDER_POST_HISTORY),
    INPUT(ORDER_INPUT),
}
