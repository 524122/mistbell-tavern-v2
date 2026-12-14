package com.mistbell.tavern.data.memory

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 一次真实抽取留下的输出。promptDigest 是回放闸门，expects 是这段对话里埋的取值。 */
@Serializable
data class LoggedSession(
    val id: String,
    val dialogue: String,
    val output: String,
    val promptDigest: String,
    val expects: List<String>,
)

/** 12 段录制。命中数字是录下来那次算的，回放再算一遍，对不上就说明选择器变了。 */
@Serializable
data class ExtractionLog(
    val model: String,
    val keywordHits: Int,
    val stale: Int,
    val noise: Int,
    val sessions: List<LoggedSession>,
)

object ExtractionLogs {
    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }

    fun encode(log: ExtractionLog): String = json.encodeToString(log)

    fun decode(text: String): ExtractionLog = json.decodeFromString(text)
}
