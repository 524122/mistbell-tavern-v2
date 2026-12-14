package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.MemorySelector
import java.io.File
import java.util.Locale

data class LongMemorySummary(
    val turns: Int,
    val messageCount: Int,
    val probes: Int,
    val effectiveProbes: Int,
    val targetChecks: Int,
    val targetHits: Int,
    val indirectTerms: Int,
    val indirectHits: Int,
    val indirectProbes: Int,
    val indirectFullHits: Int,
    val staleProbes: Int,
    val staleHitProbes: Int,
    val memoryLines: Int,
    val irrelevantLines: Int,
    val memoryBudget: Int,
    val avgMemoryTokens: Double,
    val maxMemoryTokens: Int,
    val avgTotalTokens: Double,
    val maxTotalTokens: Int,
    val minWindow: Int,
    val maxWindow: Int,
    val minTruncated: Int,
    val maxTruncated: Int,
    val branchChecks: Int,
    val branchLeaks: Int,
    val branchAControl: Boolean,
    val lockMisfires: Int,
    val lockedConflictKept: Boolean,
    val oldWorksActive: Boolean,
    val oldLinActive: Int,
    val plannedFacts: Int,
    val insertedMain: Int,
    val storeAtEnd: Int,
    val elapsedMs: Double,
    val failures: List<String>,
)

object LongMemoryReport {
    fun write(result: LongMemoryResult): LongMemorySummary {
        return writeReport(result, "long-memory-report.md", "长对话记忆基线（ORACLE 离线）", "", recorded = false)
    }

    fun writeRecorded(
        result: LongMemoryResult,
        model: String,
    ): LongMemorySummary {
        return writeReport(
            result,
            "long-memory-recorded-report.md",
            "长对话记忆基线（RECORDED 真实抽取录制）",
            "- 模型：$model（真实录制，回放不打网络）",
            recorded = true,
        )
    }

    private fun writeReport(
        result: LongMemoryResult,
        fileName: String,
        title: String,
        extra: String,
        recorded: Boolean,
    ): LongMemorySummary {
        val summary = summarize(result)
        val file = reportFile(fileName)
        file.parentFile?.mkdirs()
        file.writeText(markdown(result, summary, title, extra, recorded))
        return summary
    }

    fun summarize(result: LongMemoryResult): LongMemorySummary {
        val runs = result.probeRuns
        val effective = runs.filter { it.effective }
        val indirect = effective.filter { it.probe.kind == LongProbeKind.INDIRECT }
        val stale = effective.filter { it.probe.kind == LongProbeKind.STALE }
        val lines = effective.sumOf { it.memoryLines.size }
        return LongMemorySummary(
            turns = LongMemoryFixture.TURNS,
            messageCount = LongMemoryFixture.mainMessages().size,
            probes = runs.size,
            effectiveProbes = effective.size,
            targetChecks = effective.sumOf { it.probe.expected.size },
            targetHits = effective.sumOf { run -> run.targetHits.count { it } },
            indirectTerms = indirect.sumOf { it.probe.expected.size },
            indirectHits = indirect.sumOf { run -> run.targetHits.count { it } },
            indirectProbes = indirect.size,
            indirectFullHits = indirect.count { run -> run.targetHits.all { it } },
            staleProbes = stale.size,
            staleHitProbes = stale.count { it.staleInjected.isNotEmpty() },
            memoryLines = lines,
            irrelevantLines = effective.sumOf { it.irrelevantLines },
            memoryBudget = MemorySelector.budgetOf(LongMemoryFixture.CONTEXT_TOKENS),
            avgMemoryTokens = effective.map { it.memoryTokens }.average(),
            maxMemoryTokens = effective.maxOfOrNull { it.memoryTokens } ?: 0,
            avgTotalTokens = effective.map { it.totalTokens }.average(),
            maxTotalTokens = effective.maxOfOrNull { it.totalTokens } ?: 0,
            minWindow = effective.minOfOrNull { it.historyIncluded } ?: 0,
            maxWindow = effective.maxOfOrNull { it.historyIncluded } ?: 0,
            minTruncated = effective.minOfOrNull { it.historyTruncated } ?: 0,
            maxTruncated = effective.maxOfOrNull { it.historyTruncated } ?: 0,
            branchChecks = result.branchChecks.size,
            branchLeaks = result.branchChecks.count { it.leaked },
            branchAControl = result.branchAControl,
            lockMisfires = result.lockMisfires,
            lockedConflictKept = result.lockedConflictKept,
            oldWorksActive = result.oldWorksActiveAtEnd,
            oldLinActive = result.oldLinActiveAtEnd,
            plannedFacts = result.plannedFacts,
            insertedMain = result.insertedMain,
            storeAtEnd = result.storeAtEnd,
            elapsedMs = result.elapsedMs,
            failures = failures(result),
        )
    }

    private fun failures(result: LongMemoryResult): List<String> {
        val out = mutableListOf<String>()
        result.probeRuns.filterNot { it.effective }.forEach { run ->
            out += "探针 ${run.probe.turn} 无效：${run.invalidReason}"
        }
        result.probeRuns.filter { it.effective }.forEach { run ->
            run.probe.expected.forEachIndexed { index, term ->
                if (!run.targetHits[index]) {
                    val where = if (run.storedTargets[index]) "选择/预算未注入" else "抽取/生命周期没保留"
                    out += "探针 ${run.probe.turn}「${run.probe.query}」缺少目标「$term」：$where"
                }
            }
            run.staleInjected.forEach { old ->
                out += "探针 ${run.probe.turn}「${run.probe.query}」仍注入旧行：$old"
            }
        }
        if (result.lockMisfires > 0) out += "锁定目标被作废或找不到：${result.lockMisfires} 次"
        if (!result.lockedConflictKept) out += "锁定中的旧事实在冲突抽取时被改写"
        if (result.oldWorksActiveAtEnd) {
            out += "库内旧条 works_at「码头」在解锁并重新抽取后仍是 active：" +
                "FactLifecycle.integrate 对同键同值的重述提前返回，没有作废旧单值；探针会被关键词命中再注入"
        }
        if (result.oldLinActiveAtEnd > 0) out += "林岚改口链里仍有 ${result.oldLinActiveAtEnd} 条旧事实未作废"
        result.branchChecks.filter { it.leaked }.forEach { out += "分支检查「${it.name}」出现了铜钥匙" }
        if (!result.branchAControl) out += "分支 A 对照未命中铜钥匙"
        return out
    }

    private fun opening(
        s: LongMemorySummary,
        title: String,
        extra: String,
        recorded: Boolean,
    ): String =
        buildString {
            appendLine("# $title")
            appendLine()
            if (extra.isNotEmpty()) appendLine(extra)
            appendLine("- 夹具：132 轮合成会话（每轮 1 条用户 + 1 条助手，共 ${s.messageCount} 条），第 60 轮后有分支 A 与重生成 B'")
            appendLine(
                "- 条件：上下文 ${LongMemoryFixture.CONTEXT_TOKENS} token，记忆预算 ${s.memoryBudget} token，" +
                    "每 ${LongMemoryFixture.INTERVAL} 条用户消息抽取一批",
            )
            val producer = if (recorded) "LongMemoryRecordedReplayTest" else "LongMemoryReplayTest"
            appendLine("- 生成：$producer 写入 build 目录，本文件不提交到仓库")
            appendLine()
            appendLine("## 指标")
            appendLine()
            appendLine("| 项 | 结果 |")
            appendLine("|---|---|")
        }

    private fun markdown(
        result: LongMemoryResult,
        s: LongMemorySummary,
        title: String,
        extra: String,
        recorded: Boolean,
    ): String {
        val budgetPct = if (s.memoryBudget == 0) 0.0 else s.avgMemoryTokens / s.memoryBudget * 100.0
        return buildString {
            append(opening(s, title, extra, recorded))
            appendLine("| 轮数 / 消息数 | ${s.turns} / ${s.messageCount} |")
            val batches = s.turns / LongMemoryFixture.INTERVAL
            if (recorded) {
                appendLine("| 抽取录制 | $batches 批 EXTRACT/LINK digest 通过；回放后入库 ${s.insertedMain} 条 |")
            } else {
                appendLine(
                    "| 抽取成功 · ORACLE 合成 | $batches 批完成；" +
                        "${s.plannedFacts} 条计划事实全部可解析，重复跳过 ${s.plannedFacts - s.insertedMain} 条 |",
                )
            }
            appendLine("| 探针 / 有效探针 | ${s.probes} / ${s.effectiveProbes} |")
            appendLine("| 有效事实召回 | ${s.targetHits}/${s.targetChecks} (${pct(s.targetHits, s.targetChecks)}) |")
            appendLine(
                "| 间接提问召回（按目标） | ${s.indirectHits}/${s.indirectTerms} " +
                    "(${pct(s.indirectHits, s.indirectTerms)}) |",
            )
            appendLine("| 间接提问召回（整题全中） | ${s.indirectFullHits}/${s.indirectProbes} |")
            appendLine("| 旧事实回潮 · 探针级 | ${s.staleHitProbes}/${s.staleProbes} |")
            appendLine(
                "| 无关注入率 · 行级 | ${s.irrelevantLines}/${s.memoryLines} " +
                    "(${pct(s.irrelevantLines, s.memoryLines)}) |",
            )
            appendLine("| 锁定误写 | ${s.lockMisfires}（冲突期间锁定保持：${s.lockedConflictKept}） |")
            appendLine("| 库内旧条仍有效（码头 / 林岚旧条） | ${if (s.oldWorksActive) 1 else 0} / ${s.oldLinActive} |")
            appendLine("| 分支泄漏 | ${s.branchLeaks}/${s.branchChecks}（分支 A 对照命中：${s.branchAControl}） |")
            appendLine(
                "| 预算占用 · 记忆块 | 平均 ${one(s.avgMemoryTokens)} / 最大 ${s.maxMemoryTokens} token；" +
                    "平均占预算 ${one(budgetPct)}% |",
            )
            appendLine(
                "| 预算占用 · 总提示词 | 平均 ${one(s.avgTotalTokens)} / 最大 ${s.maxTotalTokens} / " +
                    "${LongMemoryFixture.CONTEXT_TOKENS} token |",
            )
            appendLine("| 历史窗口 | 保留 ${s.minWindow}–${s.maxWindow} 条，截断 ${s.minTruncated}–${s.maxTruncated} 条 |")
            if (recorded) {
                appendLine("| 入库事实 | 主会话回放去重后入库 ${s.insertedMain} 条，结束时 ${s.storeAtEnd} 条（含被作废行） |")
            } else {
                appendLine(
                    "| 合成事实 | 计划 ${s.plannedFacts} 条，主会话去重后入库 ${s.insertedMain} 条，" +
                        "结束时 ${s.storeAtEnd} 条（含早期被作废行） |",
                )
            }
            appendLine(
                "| 处理耗时（本次运行） | 总 ${one(s.elapsedMs)} ms；" +
                    "探针装配中位 ${one(median(result.probeRuns.map { it.elapsedMs }))} ms |",
            )
            append(tail(s, recorded))
        }
    }

    private fun tail(
        s: LongMemorySummary,
        recorded: Boolean,
    ): String =
        buildString {
            appendLine()
            appendLine("## 失败样例")
            appendLine()
            if (s.failures.isEmpty()) appendLine("无。") else s.failures.forEach { appendLine("- $it") }
            appendLine()
            appendLine("## 这次没有验证")
            appendLine()
            if (recorded) {
                appendLine("- 最终回答正确率：录制包含 44 批 EXTRACT/LINK，没有让主模型回答探针。")
                appendLine("- 分支 A 的铜钥匙事实由夹具直接给出，不来自真实抽取；分支隔离只验证了这两条路径的过滤。")
            } else {
                appendLine("- 真实模型抽取（RECORDED）与最终回答正确率：需要 MISTBELL_EVAL_API_KEY，未在质量门内运行。")
            }
            appendLine("- 仅一段会话，样本量小；结论只覆盖这套夹具与当前生产管线。")
        }

    private fun pct(
        numerator: Int,
        denominator: Int,
    ): String = if (denominator == 0) "0.0%" else one(numerator * 100.0 / denominator) + "%"

    private fun one(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid]
    }

    private fun reportFile(fileName: String): File {
        val module = if (File("src/main").isDirectory) File(".") else File("app")
        return File(module, "build/reports/memory-eval/$fileName")
    }
}
