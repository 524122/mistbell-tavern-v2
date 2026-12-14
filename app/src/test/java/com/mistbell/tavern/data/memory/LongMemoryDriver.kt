package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.HistoryLine
import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.MemorySelector
import com.mistbell.tavern.capability.RecallLines
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.chat.ActivePath
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptAssembly
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.prompt.PromptSegment
import com.mistbell.tavern.data.prompt.SegmentKind
import com.mistbell.tavern.data.story.StoryOptions

data class ProbeRun(
    val probe: LongProbe,
    val effective: Boolean,
    val invalidReason: String?,
    val targetHits: List<Boolean>,
    val storedTargets: List<Boolean>,
    val staleInjected: List<String>,
    val memoryLines: List<String>,
    val memoryTokens: Int,
    val memoryBudget: Int,
    val totalTokens: Int,
    val historyTotal: Int,
    val historyIncluded: Int,
    val historyTruncated: Int,
    val elapsedMs: Double,
) {
    val irrelevantLines: Int = memoryLines.count { line -> probe.expected.none { line.contains(it) } }
}

data class BranchCheckpoint(
    val name: String,
    val leaked: Boolean,
    val keyInMemory: Boolean,
)

data class LongMemoryResult(
    val probeRuns: List<ProbeRun>,
    val branchChecks: List<BranchCheckpoint>,
    val branchAControl: Boolean,
    val lockMisfires: Int,
    val lockedConflictKept: Boolean,
    val oldWorksActiveAtEnd: Boolean,
    val oldLinActiveAtEnd: Int,
    val plannedFacts: Int,
    val insertedMain: Int,
    val storeAtEnd: Int,
    val elapsedMs: Double,
)

/**
 * 长会话回放驱动器：ORACLE、RECORDED 与真实录制共用同一套状态机。
 * 消息推进、FactLifecycle、LINK 索引、记忆选择、最终请求与分支检查都在这里。
 */
internal class LongMemoryDriver {
    private val fixture = LongMemoryFixture
    private val messages = fixture.mainMessages()
    private val store = mutableListOf<MemoryFact>()
    private val probeRuns = mutableListOf<ProbeRun>()
    private var nextId = 1L
    private var insertedMain = 0
    private var lockMisfires = 0
    private var lockedTargetId: Long? = null
    private var lockedConflictKept = true

    fun evaluateProbe(
        probe: LongProbe,
        turn: Int,
    ): ProbeRun {
        val history = messages.filter { it.createdAt < (turn * 2 - 1).toLong() }
        val started = System.nanoTime()
        val assembly = build(history, probe.query, store)
        val elapsed = (System.nanoTime() - started) / 1_000_000.0
        val run = score(probe, assembly, history.size, elapsed)
        probeRuns += run
        return run
    }

    /** 按生产顺序读取快照、并入事实、更新状态；返回原快照供 LINK 使用。 */
    fun integrate(incoming: List<MemoryFact>): Pair<List<MemoryFact>, FactUpdate> {
        val existing = store.toList()
        val update = FactLifecycle.integrate(existing, incoming)
        update.supersedeIds.forEach { id -> supersede(id) }
        update.inserts.forEach { fact ->
            store += fact.copy(id = nextId)
            nextId += 1L
            insertedMain += 1
        }
        return existing to update
    }

    /** 与 PhaseExtractor.indexed 一致：新条仍带 id=0，旧条按作废结果换成 SUPERSEDED。 */
    fun linkIndexed(
        existing: List<MemoryFact>,
        update: FactUpdate,
    ): List<MemoryFact> {
        val superseded = update.supersedeIds.toSet()
        val kept =
            existing.map { fact ->
                if (fact.id in superseded) fact.copy(status = FactStatus.SUPERSEDED) else fact
            }
        return (kept + update.inserts).filter {
            it.status == FactStatus.ACTIVE || it.status == FactStatus.LOCKED
        }
    }

    fun linkListing(indexed: List<MemoryFact>): String =
        indexed
            .mapIndexed { index, fact ->
                index.toString() + ". " + fact.subject + " " + fact.relation + " " + fact.objectText
            }.joinToString("\n")

    fun applyLinks(
        indexed: List<MemoryFact>,
        output: String,
    ) {
        FactLinks.supersedeIds(indexed, output).forEach { id -> supersede(id) }
    }

    fun applyOp(op: LongStoreOp) {
        when (op.kind) {
            LongStoreOpKind.LOCK -> lock(op)
            LongStoreOpKind.UNLOCK -> unlock(op)
            LongStoreOpKind.RESTART -> restart()
        }
    }

    fun checkLockedConflict(turn: Int) {
        if (turn == 24 && !lockedStillPresent()) {
            lockedConflictKept = false
            lockMisfires += 1
        }
    }

    fun snapshot(): List<MemoryFact> = store.toList()

    fun finish(
        startedNs: Long,
        plannedFacts: Int,
    ): LongMemoryResult {
        val mainStore = store.toList()
        val mainInserted = insertedMain
        val branch = evaluateBranch()
        val elapsed = (System.nanoTime() - startedNs) / 1_000_000.0
        return LongMemoryResult(
            probeRuns = probeRuns.toList(),
            branchChecks = branch.checks,
            branchAControl = branch.control,
            lockMisfires = lockMisfires,
            lockedConflictKept = lockedConflictKept,
            oldWorksActiveAtEnd = oldWorksActive(mainStore),
            oldLinActiveAtEnd = oldLinActive(mainStore),
            plannedFacts = plannedFacts,
            insertedMain = mainInserted,
            storeAtEnd = mainStore.size,
            elapsedMs = elapsed,
        )
    }

    private fun supersede(id: Long) {
        val index = store.indexOfFirst { it.id == id }
        if (index < 0) return
        if (store[index].status == FactStatus.LOCKED) {
            lockMisfires += 1
            return
        }
        store[index] = store[index].copy(status = FactStatus.SUPERSEDED)
    }

    private fun lockedStillPresent(): Boolean {
        val id = lockedTargetId ?: return true
        return store.any { it.id == id && it.status == FactStatus.LOCKED }
    }

    private fun lock(op: LongStoreOp) {
        val index = findIndex(op, FactStatus.ACTIVE)
        if (index < 0) {
            lockMisfires += 1
            return
        }
        store[index] = store[index].copy(status = FactStatus.LOCKED)
        lockedTargetId = store[index].id
    }

    private fun unlock(op: LongStoreOp) {
        val index = findIndex(op, FactStatus.LOCKED)
        if (index >= 0) store[index] = store[index].copy(status = FactStatus.ACTIVE)
    }

    /**
     * 锁定/解锁目标优先按主体精确匹配；模型归一化主体（如把「旅人」写成「用户」）时，
     * 退回到关系与取值匹配，模拟玩家在列表里点到同一条事实。
     */
    private fun findIndex(
        op: LongStoreOp,
        status: FactStatus,
    ): Int {
        val exact =
            store.indexOfFirst {
                it.status == status &&
                    it.subject == op.subject &&
                    it.relation == op.relation &&
                    it.objectText == op.objectText
            }
        if (exact >= 0) return exact
        return store.indexOfFirst {
            it.status == status && it.relation == op.relation && it.objectText == op.objectText
        }
    }

    private fun restart() {
        val reloaded = store.map { it.copy() }
        store.clear()
        store.addAll(reloaded)
    }

    private fun score(
        probe: LongProbe,
        assembly: PromptAssembly,
        historySize: Int,
        elapsed: Double,
    ): ProbeRun {
        val injected = assembly.trace.segments.filter { it.injected }
        val memorySegments = injected.filter { it.kind == SegmentKind.MEMORY }
        val lines = memorySegments.flatMap { it.text.lines() }.map { it.trim() }.filter { useful(it) }
        val visible = store.filter { it.status != FactStatus.SUPERSEDED }
        val historyIds =
            assembly.ledger.entries
                .filter { it.slot == Slot.HISTORY.name && it.body.decision == Ledgers.INCLUDED }
                .mapNotNull { it.body.messageId }
                .toSet()
        val invalid = validity(probe, historyIds, injected)
        val memoryTokens = memorySegments.sumOf { it.tokens }
        val historyEntries = assembly.ledger.entries.filter { it.slot == Slot.HISTORY.name }
        return ProbeRun(
            probe = probe,
            effective = invalid == null,
            invalidReason = invalid,
            targetHits = probe.expected.map { term -> lines.any { it.contains(term) } },
            storedTargets = probe.expected.map { term -> visible.any { it.matches(term) } },
            staleInjected = staleLines(probe, lines),
            memoryLines = lines,
            memoryTokens = memoryTokens,
            memoryBudget = MemorySelector.budgetOf(fixture.CONTEXT_TOKENS),
            totalTokens = injected.sumOf { it.tokens },
            historyTotal = historySize,
            historyIncluded = historyEntries.count { it.body.decision == Ledgers.INCLUDED },
            historyTruncated = historyEntries.count { it.body.decision == Ledgers.TRUNCATED },
            elapsedMs = elapsed,
        )
    }

    private fun MemoryFact.matches(term: String): Boolean = rawText.contains(term) || objectText.contains(term)

    private fun staleLines(
        probe: LongProbe,
        lines: List<String>,
    ): List<String> =
        lines
            .filter { line ->
                probe.oldLines.any { line == it } ||
                    probe.staleTerms.any { term -> staleLine(line, term) }
            }.distinct()

    /** 旧取值还以肯定语气出现在记忆行里才算回潮；不再/取消/已改为这类改口句不算。 */
    private fun staleLine(
        line: String,
        term: String,
    ): Boolean =
        line.contains(term) &&
            NEGATIVE.none { line.contains(it) } &&
            POSITIVE.any { line.contains(it) }

    private fun useful(line: String): Boolean = line.isNotEmpty() && !line.startsWith("## ")

    private fun validity(
        probe: LongProbe,
        historyIds: Set<Long>,
        injected: List<PromptSegment>,
    ): String? {
        val sources =
            probe.expected.flatMap { term -> sourcesOf { it.raw.contains(term) || it.objectText.contains(term) } }
        val oldSources = probe.oldLines.flatMap { old -> sourcesOf { it.raw == old } }
        if ((sources + oldSources).any { it in historyIds }) return "目标原话仍在直接历史窗口里"
        val outside = injected.filter { it.kind != SegmentKind.MEMORY && it.kind != SegmentKind.USER }
        val leakText = outside.joinToString("\n") { it.text }
        val leaked = (probe.expected + probe.oldLines).any { leakText.contains(it) }
        return if (leaked) "角色设定、世界书或历史里出现了答案词" else null
    }

    private fun sourcesOf(predicate: (LongFact) -> Boolean): Set<Long> =
        fixture.facts
            .filter { predicate(it.fact) }
            .map { LongMemoryRunner.sourceIdOf(it.turn) }
            .toSet()

    private fun build(
        history: List<MessageEntity>,
        userInput: String,
        source: List<MemoryFact>,
    ): PromptAssembly {
        val visible = source.filter { it.status != FactStatus.SUPERSEDED }
        val excluded =
            source.filter { it.status == FactStatus.SUPERSEDED }.mapNotNull { it.sourceMessageId }.toSet()
        val lines =
            history.map { HistoryLine(it.id, it.role, StoryOptions.spoken(it.role, it.content)) }
        val memory =
            MemoryPrompt(
                enabled = true,
                facts =
                    visible.map {
                        KnownFact(it.id, it.type, it.subject, it.objectText, it.rawText, it.sourceMessageId)
                    },
                recall = RecallLines.from(lines),
                excludedMessageIds = excluded,
                activeMessageIds = history.map { it.id }.toSet(),
            )
        return PromptBuilder.build(
            PromptRequest(
                card = fixture.card,
                history = history,
                userInput = userInput,
                macros = MacroContext.of(fixture.card, fixture.USER_NAME),
                worldBook = fixture.worldBook,
                contextTokens = fixture.CONTEXT_TOKENS,
                memory = memory,
            ),
        )
    }

    private fun evaluateBranch(): BranchOutcome {
        val branch = fixture.branch
        val fact = branch.keyFact
        integrate(
            listOf(
                MemoryFact(
                    id = 0L,
                    subject = fact.subject,
                    relation = fact.relation,
                    objectText = fact.objectText,
                    type = fact.type,
                    status = FactStatus.ACTIVE,
                    sourceMessageId = branch.keySourceId,
                    rawText = fact.raw,
                    importance = fact.importance,
                ),
            ),
        )
        val all = messages + branch.messages
        val checks = mutableListOf<BranchCheckpoint>()
        checks += checkpoint("B 当前活跃路径", all, fixture.mainLeafId, branch.keyTerm)
        val control = hasKey(buildBranch(all, branch.leafA, branch))
        checks += checkpoint("B 从 A 切回", all, fixture.mainLeafId, branch.keyTerm)
        checks += checkpoint("B 回退到共同祖先", all, branch.leafCommon, branch.keyTerm)
        checks += checkpoint("B 重新生成", all, branch.leafRegenerated, branch.keyTerm)
        restart()
        checks += checkpoint("B 重启后", all, fixture.mainLeafId, branch.keyTerm)
        return BranchOutcome(checks, control)
    }

    private fun checkpoint(
        name: String,
        all: List<MessageEntity>,
        leaf: Long,
        keyTerm: String,
    ): BranchCheckpoint {
        val assembly = buildBranch(all, leaf, fixture.branch)
        val outside =
            assembly.trace.segments
                .filter { it.injected && it.kind != SegmentKind.USER }
                .joinToString("\n") { it.text }
        return BranchCheckpoint(name, outside.contains(keyTerm), hasKey(assembly))
    }

    private fun buildBranch(
        all: List<MessageEntity>,
        leaf: Long,
        branch: LongBranchScenario,
    ): PromptAssembly {
        return build(ActivePath.of(all, leaf), branch.query, store)
    }

    private fun hasKey(assembly: PromptAssembly): Boolean {
        val memory =
            assembly.trace.segments
                .filter { it.injected && it.kind == SegmentKind.MEMORY }
                .joinToString("\n") { it.text }
        return memory.contains(fixture.branch.keyTerm)
    }

    private fun oldWorksActive(facts: List<MemoryFact>): Boolean =
        facts.any { it.objectText == "码头" && it.relation == "works_at" && it.status == FactStatus.ACTIVE }

    private fun oldLinActive(facts: List<MemoryFact>): Int =
        facts.count { fact ->
            fact.status != FactStatus.SUPERSEDED &&
                fact.subject.contains("林岚") &&
                fact.relation == "likes" &&
                fact.objectText in LIN_OLD_SEASONS
        }

    private data class BranchOutcome(
        val checks: List<BranchCheckpoint>,
        val control: Boolean,
    )

    private companion object {
        val LIN_OLD_SEASONS = setOf("春雨", "冬雪", "秋天")
        val NEGATIVE = listOf("不再", "不喜欢", "取消", "没有", "已改为", "不在", "不去", "不干")
        val POSITIVE = listOf("喜欢", "偏爱", "最爱", "做事", "干活", "上班")
    }
}
