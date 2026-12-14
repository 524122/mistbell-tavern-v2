package com.mistbell.tavern.data.memory

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 一批真实录制的抽取与对照输出。batch 是这批结束时的轮次（3 的倍数）。 */
@Serializable
data class RecordedLongBatch(
    val batch: Int,
    val dialogue: String,
    val extractOutput: String,
    val extractDigest: String,
    val linkListing: String = "",
    val linkOutput: String = "",
    val linkDigest: String = "",
)

/** 132 轮长会话的真实录制；命中数字是录制时算的，回放对不上要重录或更新基线。 */
@Serializable
data class LongMemoryLog(
    val model: String,
    val turns: Int,
    val batches: List<RecordedLongBatch>,
    val targetHits: Int = -1,
    val targetChecks: Int = -1,
    val indirectHits: Int = -1,
    val indirectTerms: Int = -1,
    val staleHitProbes: Int = -1,
    val staleProbes: Int = -1,
)

object LongMemoryLogs {
    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }

    fun encode(log: LongMemoryLog): String = json.encodeToString(log)

    fun decode(text: String): LongMemoryLog = json.decodeFromString(text)
}
