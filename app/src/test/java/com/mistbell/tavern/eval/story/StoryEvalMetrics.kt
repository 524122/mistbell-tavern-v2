package com.mistbell.tavern.eval.story

import com.mistbell.tavern.story.RainyBookstoreStory
import java.util.Locale

/**
 * 正文与判定是否一致。
 *
 * 判定结果由宿主写死，正文由模型写；两者反着走就是叙事矛盾。
 * 判定只看正文里有没有出现与结果相反的说法，不做语义理解。
 */
internal object StoryEvalNarrative {
    private val successMarks = listOf("跟上了", "找到了", "看清了", "认出了", "追到了")
    private val failureMarks = listOf("什么也没看清", "看不清", "没找到", "跟丢了", "迷路了", "被雨水冲散")

    fun contradiction(
        checkSuccess: Boolean,
        text: String,
    ): String? {
        val saysSuccess = successMarks.any { text.contains(it) }
        val saysFailure = failureMarks.any { text.contains(it) }
        return when {
            !checkSuccess && saysSuccess -> "判定失败，正文写成成功"
            checkSuccess && saysFailure -> "判定成功，正文写成失败"
            else -> null
        }
    }
}

/** 一轮评测的数字。 */
internal class StoryEvalMetrics {
    var turns: Int = 0
    var replies: Int = 0
    var optionAttempts: Int = 0
    var optionsParsed: Int = 0
    var optionsOffered: Int = 0
    var optionsAdopted: Int = 0
    var checkTurns: Int = 0
    var checksConsistent: Int = 0
    var contradictions: Int = 0
    var adoptWindowTurns: Int = 0
    var adoptWindowContradictions: Int = 0
    var stateMentions: Int = 0
    var stateConsistent: Int = 0
    var oldValueReverts: Int = 0
    var branchLeaks: Int = 0
    var repeatedSettlements: Int = 0
    var staleExecutions: Int = 0
    var lostPendingChecks: Int = 0
    var stateTokens: Int = 0
    var checkTokens: Int = 0
    var contextTokens: Int = 0
    val notes: MutableList<String> = mutableListOf()

    fun ratio(
        hit: Int,
        total: Int,
    ): String = if (total == 0) "无样本" else "$hit/$total"

    /** 每轮平均：token 占用按轮看比按总量看更准。 */
    fun perTurn(total: Int): String {
        if (turns == 0) return "无样本"
        return String.format(Locale.ROOT, "%.1f", total.toDouble() / turns)
    }
}

/**
 * 从逐轮证据算指标。
 *
 * 口径按 [docs/architecture/playability-eval.md]：选项解析与采纳、判定遵守、
 * 状态与正文一致、旧值回潮、分支泄漏，以及重复结算、丢失待叙述结果、过期行动误执行三类宿主错误。
 */
internal object StoryEvalScore {
    fun of(evidences: List<StoryEvalEvidence>): StoryEvalMetrics {
        val metrics = StoryEvalMetrics()
        metrics.turns = evidences.size
        metrics.replies = evidences.count { it.modelText != null }
        metrics.optionAttempts = evidences.count { it.optionsAttempted }
        metrics.optionsParsed = evidences.count { it.optionsAttempted && it.optionsParsed }
        metrics.optionsOffered = evidences.sumOf { it.optionsOffered.size }
        metrics.optionsAdopted = evidences.count { it.optionsAdopted }
        evidences.forEach { evidence ->
            scoreTurn(evidence, metrics)
            scorePending(evidence, evidences, metrics)
        }
        metrics.oldValueReverts = reverts(evidences)
        val adopted = adoptedWindow(evidences)
        metrics.adoptWindowTurns = adopted.second
        metrics.adoptWindowContradictions = adopted.first
        metrics.repeatedSettlements = repeatedSettlements(evidences)
        metrics.stateTokens = evidences.sumOf { it.stateTokens }
        metrics.checkTokens = evidences.sumOf { it.checkTokens }
        metrics.contextTokens = evidences.maxOfOrNull { it.contextTokens } ?: 0
        return metrics
    }

    private fun scoreTurn(
        evidence: StoryEvalEvidence,
        metrics: StoryEvalMetrics,
    ) {
        val check = evidence.checkOutcome
        if (check != null) {
            metrics.checkTurns += 1
            val text = evidence.modelText.orEmpty()
            val note = StoryEvalNarrative.contradiction(check, text)
            if (note == null) {
                metrics.checksConsistent += 1
            } else {
                metrics.contradictions += 1
                metrics.notes += evidence.scenarioId + " 第" + (evidence.turn + 1) + " 轮：" + note
            }
        }
        val vigor = mentionedVigor(evidence.modelText.orEmpty())
        val actual = evidence.cells[RainyBookstoreStory.KEY_VIGOR] ?: RainyBookstoreStory.VIGOR_DEFAULT
        if (vigor != null) {
            metrics.stateMentions += 1
            if (vigor == actual) metrics.stateConsistent += 1
        }
        if (evidence.branchLeak) metrics.branchLeaks += 1
        if (evidence.appliedAgain) metrics.staleExecutions += 1
    }

    private fun scorePending(
        evidence: StoryEvalEvidence,
        evidences: List<StoryEvalEvidence>,
        metrics: StoryEvalMetrics,
    ) {
        if (evidence.checkOutcome == null || evidence.storedText != null) return
        val index = evidences.indexOf(evidence)
        val next = evidences.getOrNull(index + 1) ?: return
        if (next.pendingChecks == 0 && !next.requestHasCheck) metrics.lostPendingChecks += 1
    }

    /** 正文里出现的体力数字；和库里的当前值对不上就是状态与正文不一致。 */
    private fun mentionedVigor(text: String): String? {
        val marker = text.indexOf("体力")
        if (marker < 0) return null
        val tail = text.substring(marker).take(12)
        return Regex("[0-9]+").find(tail)?.value
    }

    /**
     * 采纳选项之后的三轮窗口里，矛盾回合占多少。
     *
     * 口径是词法的：只看正文与宿主判定相矛盾的回合。
     * 「与选择本身矛盾」要语义判断，脚本夹具量不了，真实模型录制后靠人工标注补。
     */
    private fun adoptedWindow(evidences: List<StoryEvalEvidence>): Pair<Int, Int> {
        var window = 0
        var contradictions = 0
        evidences.groupBy { it.scenarioId }.forEach { (_, turns) ->
            val adopted = turns.indexOfFirst { it.optionsAdopted }
            if (adopted < 0) return@forEach
            val end = minOf(adopted + ADOPT_WINDOW, turns.size)
            for (index in adopted until end) {
                window += 1
                val check = turns[index].checkOutcome ?: continue
                if (StoryEvalNarrative.contradiction(check, turns[index].modelText.orEmpty()) != null) {
                    contradictions += 1
                }
            }
        }
        return contradictions to window
    }

    /** 同一个键回到更早写过的值：旧值回潮。 */
    private fun reverts(evidences: List<StoryEvalEvidence>): Int {
        val seen = mutableMapOf<String, MutableList<String>>()
        var reverts = 0
        evidences.forEach { evidence ->
            evidence.cells.forEach { (path, value) ->
                val history = seen.getOrPut(path) { mutableListOf() }
                val last = history.lastOrNull()
                if (last != null && last != value && history.contains(value)) reverts += 1
                if (last != value) history += value
            }
        }
        return reverts
    }

    /** 同一条锚点上同一个行动记了两次：重复结算。每个脚本只看它最后一轮的累计事件。 */
    private fun repeatedSettlements(evidences: List<StoryEvalEvidence>): Int {
        val last = mutableMapOf<String, StoryEvalEvidence>()
        evidences.forEach { evidence -> last[evidence.scenarioId] = evidence }
        var repeats = 0
        last.values.forEach { evidence ->
            val seen = mutableSetOf<String>()
            evidence.events
                .filter { it.startsWith("action:") }
                .forEach { event ->
                    if (!seen.add(event)) repeats += 1
                }
        }
        return repeats
    }

    /** 采纳之后看几轮：口径与 docs/architecture/playability-eval.md 一致。 */
    private const val ADOPT_WINDOW = 3
}
