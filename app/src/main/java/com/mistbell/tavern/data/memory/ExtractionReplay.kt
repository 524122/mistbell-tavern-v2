package com.mistbell.tavern.data.memory

import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.core.PhaseDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 抽取录制回放。
 *
 * 先比当前 EXTRACT 提示词的摘要和录制里的 promptDigest。
 * 对不上就停，不解析输出，也不把事实写进记忆。改了提示词必须重录。
 */
class ReplayStopped(
    val recorded: String,
    val current: String,
) : IllegalStateException("回放停止：EXTRACT 的 digest 对不上，要重录再回放")

@Serializable
data class ExtractionRecording(
    val phase: String,
    val dialogue: String,
    val output: String,
    val promptDigest: String,
    val sourceMessageId: Long? = null,
)

object ExtractionReplay {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(text: String): ExtractionRecording = json.decodeFromString(text)

    fun replay(recording: ExtractionRecording): List<MemoryFact> {
        val current = PhaseDigest.of(ExtractPrompts.EXTRACT, recording.dialogue)
        val samePhase = recording.phase == Phase.EXTRACT.name
        if (!samePhase || current != recording.promptDigest) {
            throw ReplayStopped(recording.promptDigest, current)
        }
        return ExtractParser.facts(recording.output, recording.sourceMessageId)
    }
}
