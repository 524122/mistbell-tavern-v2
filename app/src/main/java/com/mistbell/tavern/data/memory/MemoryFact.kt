package com.mistbell.tavern.data.memory

/**
 * 一条会话事实。锁定的不会被作废；作废的不再注入。
 *
 * 落库用小写字符串，读不认识的值按还有效处理，避免一条脏数据把选择器打崩。
 */
enum class FactStatus {
    ACTIVE,
    SUPERSEDED,
    LOCKED,
    ;

    fun storage(): String =
        when (this) {
            ACTIVE -> "active"
            SUPERSEDED -> "superseded"
            LOCKED -> "locked"
        }

    companion object {
        fun fromStorage(value: String): FactStatus = entries.firstOrNull { it.storage() == value } ?: ACTIVE
    }
}

data class MemoryFact(
    val id: Long,
    val subject: String,
    val relation: String,
    val objectText: String,
    val type: String,
    val status: FactStatus,
    val sourceMessageId: Long?,
    val rawText: String,
    val importance: Double,
)

/** 一次并入新事实的结果：要改状态的旧 id，以及要插入的新行（含批内已被作废的）。 */
data class FactUpdate(
    val supersedeIds: List<Long>,
    val inserts: List<MemoryFact>,
)
