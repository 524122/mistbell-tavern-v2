package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.MemorySelector
import com.mistbell.tavern.core.Phase

/**
 * 把录制输出走一遍回放闸门、作废和选择器。
 *
 * 先比 digest。对不上就停，后面的命中数字不会被算出来。
 * stale 只问旧的 likes 春雨是否还有效：同一主体上的 dislikes 春雨是另一条否定事实。
 * noise 是关键词探针注入块里出现「路灯」的次数，只描述这批短对话，不是长对话噪声率。
 */
data class SessionScore(
    val hits: Int,
    val probes: Int,
    val stale: Int,
    val noise: Int,
)

object RecordedScores {
    const val CONTEXT = 480

    fun replay(log: ExtractionLog): SessionScore {
        val scores = log.sessions.map { session -> score(parsed(session), session.expects) }
        return total(scores)
    }

    fun score(
        facts: List<MemoryFact>,
        expects: List<String>,
    ): SessionScore {
        val visible =
            FactLifecycle
                .integrate(emptyList(), facts)
                .inserts
                .filter { it.status == FactStatus.ACTIVE }
        val prompt = MemoryPrompt(enabled = true, facts = known(visible))
        var hits = 0
        var noise = 0
        expects.forEach { expect ->
            val block = MemorySelector.blocks(prompt, expect, CONTEXT).facts.orEmpty()
            if (block.contains(expect)) hits += 1
            if (block.contains(LAMP)) noise += 1
        }
        val stale = if (oldLikeRemains(visible)) 1 else 0
        return SessionScore(hits, expects.size, stale, noise)
    }

    private fun oldLikeRemains(facts: List<MemoryFact>): Boolean {
        return facts.any { fact -> fact.relation == LIKES && fact.objectText == RAIN }
    }

    private fun parsed(session: LoggedSession): List<MemoryFact> {
        return ExtractionReplay.replay(
            ExtractionRecording(
                phase = Phase.EXTRACT.name,
                dialogue = session.dialogue,
                output = session.output,
                promptDigest = session.promptDigest,
            ),
        )
    }

    private fun known(facts: List<MemoryFact>): List<KnownFact> {
        return facts.mapIndexed { index, fact ->
            KnownFact(index + 1L, fact.type, fact.subject, fact.objectText, fact.rawText)
        }
    }

    private fun total(scores: List<SessionScore>): SessionScore {
        return SessionScore(
            hits = scores.sumOf { it.hits },
            probes = scores.sumOf { it.probes },
            stale = scores.sumOf { it.stale },
            noise = scores.sumOf { it.noise },
        )
    }

    private const val RAIN = "春雨"
    private const val LAMP = "路灯"
    private const val LIKES = "likes"
}
