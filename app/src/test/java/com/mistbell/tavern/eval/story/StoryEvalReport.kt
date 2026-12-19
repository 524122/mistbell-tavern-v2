package com.mistbell.tavern.eval.story

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * 评测产物：逐轮证据的 JSON 与可读报告。
 *
 * 都写在 build 目录，不进仓库：里面有完整正文与请求体，属于本地评测材料。
 */
internal object StoryEvalReport {
    const val DIR = "story-eval"
    private const val BODY_LIMIT = 60

    fun dir(): File = File("build/reports/$DIR").apply { mkdirs() }

    fun write(
        title: String,
        evidences: List<StoryEvalEvidence>,
        metrics: StoryEvalMetrics,
    ): File {
        val file = File(dir(), "story-consistency.md")
        file.writeText(markdown(title, evidences, metrics), Charsets.UTF_8)
        File(dir(), "story-consistency.json").writeText(json(evidences, metrics), Charsets.UTF_8)
        return file
    }

    private fun markdown(
        title: String,
        evidences: List<StoryEvalEvidence>,
        metrics: StoryEvalMetrics,
    ): String {
        val out = StringBuilder()
        out.appendLine("# $title")
        out.appendLine()
        appendMetrics(out, metrics)
        appendTurns(out, evidences)
        appendChecks(out, evidences)
        if (metrics.notes.isNotEmpty()) {
            out.appendLine()
            out.appendLine("## 失败分析")
            out.appendLine()
            metrics.notes.forEach { out.appendLine("- $it") }
        }
        return out.toString()
    }

    /** 指标表：口径在 docs/architecture/playability-eval.md，这里只给数字。 */
    private fun appendMetrics(
        out: StringBuilder,
        metrics: StoryEvalMetrics,
    ) {
        out.appendLine("| 指标 | 值 |")
        out.appendLine("|---|---|")
        out.appendLine("| 回合数 | " + metrics.turns + " |")
        out.appendLine("| 模型回复轮数 | " + metrics.replies + " |")
        out.appendLine("| 选项解析成功率 | " + metrics.ratio(metrics.optionsParsed, metrics.optionAttempts) + " |")
        out.appendLine("| 选项采纳率 | " + metrics.ratio(metrics.optionsAdopted, metrics.optionsOffered) + " |")
        out.appendLine("| 判定遵守率 | " + metrics.ratio(metrics.checksConsistent, metrics.checkTurns) + " |")
        out.appendLine("| 状态与正文一致率 | " + metrics.ratio(metrics.stateConsistent, metrics.stateMentions) + " |")
        out.appendLine("| 叙事矛盾 | " + metrics.contradictions + " |")
        out.appendLine(
            "| 采纳后三轮内矛盾率（词法） | " +
                metrics.ratio(metrics.adoptWindowContradictions, metrics.adoptWindowTurns) + " |",
        )
        out.appendLine("| 旧值回潮 | " + metrics.oldValueReverts + " |")
        out.appendLine("| 分支泄漏 | " + metrics.branchLeaks + " |")
        out.appendLine("| 重复结算 | " + metrics.repeatedSettlements + " |")
        out.appendLine("| 丢失待叙述结果 | " + metrics.lostPendingChecks + " |")
        out.appendLine("| 过期行动误执行 | " + metrics.staleExecutions + " |")
        out.appendLine("| 状态 token · 合计 | " + metrics.stateTokens + " |")
        out.appendLine("| 状态 token · 每轮平均 | " + metrics.perTurn(metrics.stateTokens) + " |")
        out.appendLine("| 判定 token · 合计 | " + metrics.checkTokens + " |")
        out.appendLine("| 判定 token · 每轮平均 | " + metrics.perTurn(metrics.checkTokens) + " |")
        out.appendLine("| 上下文预算 | " + metrics.contextTokens + " |")
        out.appendLine()
    }

    /** 逐轮对照：玩家画面、宿主结算、库内记录与下一轮请求摆在一行里看。 */
    private fun appendTurns(
        out: StringBuilder,
        evidences: List<StoryEvalEvidence>,
    ) {
        out.appendLine("## 逐轮对照")
        out.appendLine()
        out.appendLine("| 脚本 | 轮 | 步骤 | 场景 | 状态行 | 判定 | 结果句 | 待叙述 | 请求含判定 | 矛盾 |")
        out.appendLine("|---|---|---|---|---|---|---|---|---|---|")
        evidences.forEach { evidence ->
            out.appendLine(
                "| " + evidence.scenarioId +
                    " | " + (evidence.turn + 1) +
                    " | " + evidence.step +
                    " | " + (evidence.sceneLabel ?: "-") +
                    " | " + (evidence.stateSummary.ifEmpty { "-" }) +
                    " | " + (evidence.checkOutcome?.toString() ?: "-") +
                    " | " + (evidence.checkSentence ?: "-") +
                    " | " + evidence.pendingChecks +
                    " | " + evidence.requestHasCheck +
                    " | " + contradictionOf(evidence) + " |",
            )
        }
    }

    /** 判定回合：宿主独占的结果句与模型自己写的正文分开列，矛盾才看得见。 */
    private fun appendChecks(
        out: StringBuilder,
        evidences: List<StoryEvalEvidence>,
    ) {
        val checked = evidences.filter { it.checkOutcome != null }
        if (checked.isEmpty()) return
        out.appendLine()
        out.appendLine("## 判定回合：宿主结果句与模型正文")
        out.appendLine()
        out.appendLine("| 脚本 | 轮 | 判定 | 宿主结果句 | 模型正文 |")
        out.appendLine("|---|---|---|---|---|")
        checked.forEach { evidence ->
            out.appendLine(
                "| " + evidence.scenarioId +
                    " | " + (evidence.turn + 1) +
                    " | " + evidence.checkOutcome.toString() +
                    " | " + (evidence.checkSentence ?: "-") +
                    " | " + oneLine(evidence.modelText.orEmpty()) + " |",
            )
        }
    }

    /** 正文压成一行：表格里看结论，不看排版。 */
    private fun oneLine(text: String): String {
        val flat = text.replace("\n", " ").trim()
        return if (flat.length <= BODY_LIMIT) flat else flat.take(BODY_LIMIT) + "…"
    }

    private fun contradictionOf(evidence: StoryEvalEvidence): String {
        val check = evidence.checkOutcome ?: return "-"
        return StoryEvalNarrative.contradiction(check, evidence.modelText.orEmpty()) ?: "-"
    }

    private fun json(
        evidences: List<StoryEvalEvidence>,
        metrics: StoryEvalMetrics,
    ): String {
        val array = JsonArray(evidences.map { StoryEvalRecord.encode(it) })
        val summary =
            buildJsonObject {
                put("turns", metrics.turns)
                put("optionAttempts", metrics.optionAttempts)
                put("optionsParsed", metrics.optionsParsed)
                put("optionsOffered", metrics.optionsOffered)
                put("optionsAdopted", metrics.optionsAdopted)
                put("checkTurns", metrics.checkTurns)
                put("checksConsistent", metrics.checksConsistent)
                put("contradictions", metrics.contradictions)
                put("adoptWindowTurns", metrics.adoptWindowTurns)
                put("adoptWindowContradictions", metrics.adoptWindowContradictions)
                put("stateMentions", metrics.stateMentions)
                put("stateConsistent", metrics.stateConsistent)
                put("oldValueReverts", metrics.oldValueReverts)
                put("branchLeaks", metrics.branchLeaks)
                put("repeatedSettlements", metrics.repeatedSettlements)
                put("lostPendingChecks", metrics.lostPendingChecks)
                put("staleExecutions", metrics.staleExecutions)
                put("stateTokens", metrics.stateTokens)
                put("checkTokens", metrics.checkTokens)
                put("contextTokens", metrics.contextTokens)
            }
        return JsonObject(mapOf("summary" to summary, "turns" to array)).toString()
    }
}

/** 证据的 JSON 编解码：真实模型录完之后可以离线回放与重新算指标。 */
internal object StoryEvalRecord {
    fun encode(evidence: StoryEvalEvidence): JsonObject =
        buildJsonObject {
            put("scenarioId", evidence.scenarioId)
            put("turn", evidence.turn)
            put("step", evidence.step)
            put("actionId", evidence.actionId)
            put("sceneLabel", evidence.sceneLabel)
            put("stateSummary", evidence.stateSummary)
            put("actionOffers", JsonArray(evidence.actionOffers.map { JsonPrimitive(it) }))
            put("pendingChecks", evidence.pendingChecks)
            put("checkOutcome", evidence.checkOutcome)
            put("checkSentence", evidence.checkSentence)
            put("modelText", evidence.modelText)
            put("storedText", evidence.storedText)
            put("cells", JsonObject(evidence.cells.mapValues { JsonPrimitive(it.value) }))
            put("events", JsonArray(evidence.events.map { JsonPrimitive(it) }))
            put("requestHasCheck", evidence.requestHasCheck)
            put("stateTokens", evidence.stateTokens)
            put("checkTokens", evidence.checkTokens)
            put("contextTokens", evidence.contextTokens)
            put("optionsOffered", JsonArray(evidence.optionsOffered.map { JsonPrimitive(it) }))
            put("optionsAttempted", evidence.optionsAttempted)
            put("optionsParsed", evidence.optionsParsed)
            put("optionsAdopted", evidence.optionsAdopted)
            put("rejected", evidence.rejected)
            put("appliedAgain", evidence.appliedAgain)
            put("branchLeak", evidence.branchLeak)
            put("error", evidence.error)
        }

    fun decode(text: String): List<StoryEvalEvidence> {
        val root = Json.parseToJsonElement(text).jsonObject
        val array = root["turns"]?.jsonArray ?: return emptyList()
        return array.map { item ->
            val obj = item.jsonObject
            val evidence = StoryEvalEvidence(text(obj, "scenarioId"), number(obj, "turn"), text(obj, "step"))
            evidence.actionId = nullableText(obj, "actionId")
            evidence.sceneLabel = nullableText(obj, "sceneLabel")
            evidence.stateSummary = text(obj, "stateSummary")
            evidence.actionOffers = strings(obj, "actionOffers")
            evidence.pendingChecks = number(obj, "pendingChecks")
            evidence.checkOutcome = obj["checkOutcome"]?.jsonPrimitive?.booleanOrNull
            evidence.checkSentence = nullableText(obj, "checkSentence")
            evidence.modelText = nullableText(obj, "modelText")
            evidence.storedText = nullableText(obj, "storedText")
            evidence.cells =
                obj["cells"]?.jsonObject?.mapValues { (_, value) -> value.jsonPrimitive.content } ?: emptyMap()
            evidence.events = strings(obj, "events")
            evidence.requestHasCheck = obj["requestHasCheck"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.stateTokens = number(obj, "stateTokens")
            evidence.checkTokens = number(obj, "checkTokens")
            evidence.contextTokens = number(obj, "contextTokens")
            evidence.optionsOffered = strings(obj, "optionsOffered")
            evidence.optionsAttempted = obj["optionsAttempted"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.optionsParsed = obj["optionsParsed"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.optionsAdopted = obj["optionsAdopted"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.rejected = nullableText(obj, "rejected")
            evidence.appliedAgain = obj["appliedAgain"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.branchLeak = obj["branchLeak"]?.jsonPrimitive?.booleanOrNull ?: false
            evidence.error = nullableText(obj, "error")
            evidence
        }
    }

    private fun text(
        obj: JsonObject,
        key: String,
    ): String = obj[key]?.jsonPrimitive?.content.orEmpty()

    private fun nullableText(
        obj: JsonObject,
        key: String,
    ): String? = obj[key]?.jsonPrimitive?.content

    private fun number(
        obj: JsonObject,
        key: String,
    ): Int = obj[key]?.jsonPrimitive?.intOrNull ?: 0

    private fun strings(
        obj: JsonObject,
        key: String,
    ): List<String> = obj[key]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
}
