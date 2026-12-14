package com.mistbell.tavern.data.memory

/**
 * 长会话 ORACLE 回放：夹具直接给出每批合成事实，不调用模型。
 * 复用 LongMemoryDriver 与生产同一套 FactLifecycle、BranchFacts、
 * MemorySelector 与 PromptBuilder（含历史窗口）。
 */
object LongMemoryRunner {
    fun run(): LongMemoryResult {
        val driver = LongMemoryDriver()
        val started = System.nanoTime()
        val fixture = LongMemoryFixture
        val probes = fixture.probes.associateBy { it.turn }
        val ops = fixture.ops.groupBy { it.turn }
        for (turn in 1..fixture.TURNS) {
            probes[turn]?.let { probe -> driver.evaluateProbe(probe, turn) }
            if (turn % fixture.INTERVAL == 0) applyBatch(driver, turn)
            ops[turn]?.forEach { op -> driver.applyOp(op) }
        }
        return driver.finish(started, fixture.facts.size)
    }

    private fun applyBatch(
        driver: LongMemoryDriver,
        turn: Int,
    ) {
        val incoming =
            LongMemoryFixture.facts
                .filter { batchEnd(it.turn) == turn }
                .map { planned ->
                    val fact = planned.fact
                    MemoryFact(
                        id = 0L,
                        subject = fact.subject,
                        relation = fact.relation,
                        objectText = fact.objectText,
                        type = fact.type,
                        status = FactStatus.ACTIVE,
                        sourceMessageId = (turn * 2 - 1).toLong(),
                        rawText = fact.raw,
                        importance = fact.importance,
                    )
                }
        driver.integrate(incoming)
        driver.checkLockedConflict(turn)
    }

    internal fun batchEnd(turn: Int): Int {
        val step = LongMemoryFixture.INTERVAL
        return ((turn + TURN_OFFSET) / step) * step
    }

    internal fun sourceIdOf(turn: Int): Long = batchEnd(turn).toLong() * 2L - 1L

    private const val TURN_OFFSET = 2
}
