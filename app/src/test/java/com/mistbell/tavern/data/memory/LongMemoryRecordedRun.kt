package com.mistbell.tavern.data.memory

import com.mistbell.tavern.core.PhaseDigest
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.story.StoryOptions

/** 一批抽取要看的 3 条用户消息与中间回复。 */
data class LongBatchScript(
    val endTurn: Int,
    val dialogue: String,
    val sourceMessageId: Long,
)

object LongMemoryBatches {
    fun all(messages: List<MessageEntity> = LongMemoryFixture.mainMessages()): List<LongBatchScript> =
        (LongMemoryFixture.INTERVAL..LongMemoryFixture.TURNS step LongMemoryFixture.INTERVAL).map { endTurn ->
            val fromTurn = endTurn - LongMemoryFixture.INTERVAL + 1
            val slice =
                messages.filter { message ->
                    val turn = ((message.id + 1) / 2).toInt()
                    turn in fromTurn..endTurn
                }
            LongBatchScript(
                endTurn = endTurn,
                dialogue = slice.joinToString("\n") { StoryOptions.dialogueLine(it.role, it.content) },
                sourceMessageId = (endTurn * 2 - 1).toLong(),
            )
        }
}

object LongMemoryRecordedRun {
    fun replay(log: LongMemoryLog): LongMemoryResult {
        val driver = LongMemoryDriver()
        val started = System.nanoTime()
        val fixture = LongMemoryFixture
        val batches = log.batches.associateBy { it.batch }
        val scripts = LongMemoryBatches.all().associateBy { it.endTurn }
        val probes = fixture.probes.associateBy { it.turn }
        val ops = fixture.ops.groupBy { it.turn }
        for (turn in 1..fixture.TURNS) {
            probes[turn]?.let { probe -> driver.evaluateProbe(probe, turn) }
            if (turn % fixture.INTERVAL == 0) replayBatch(driver, scripts.getValue(turn), batches.getValue(turn))
            ops[turn]?.forEach { op -> driver.applyOp(op) }
        }
        return driver.finish(started, fixture.facts.size)
    }

    private fun replayBatch(
        driver: LongMemoryDriver,
        script: LongBatchScript,
        recorded: RecordedLongBatch,
    ) {
        val digest = PhaseDigest.of(ExtractPrompts.EXTRACT, script.dialogue)
        if (recorded.dialogue != script.dialogue || recorded.extractDigest != digest) {
            throw ReplayStopped(recorded.extractDigest, digest)
        }
        val facts = ExtractParser.facts(recorded.extractOutput, script.sourceMessageId)
        val (existing, update) = driver.integrate(facts)
        val indexed = driver.linkIndexed(existing, update)
        if (indexed.isNotEmpty()) replayLink(driver, indexed, recorded)
        driver.checkLockedConflict(script.endTurn)
    }

    private fun replayLink(
        driver: LongMemoryDriver,
        indexed: List<MemoryFact>,
        recorded: RecordedLongBatch,
    ) {
        val listing = driver.linkListing(indexed)
        val digest = PhaseDigest.of(ExtractPrompts.LINK, listing)
        if (recorded.linkListing != listing || recorded.linkDigest != digest) {
            throw ReplayStopped(recorded.linkDigest, digest)
        }
        driver.applyLinks(indexed, recorded.linkOutput)
    }
}

object LongMemoryLiveRun {
    suspend fun record(
        model: String,
        ask: suspend (system: String, user: String) -> String,
    ): LongMemoryLog {
        val driver = LongMemoryDriver()
        val fixture = LongMemoryFixture
        val ops = fixture.ops.groupBy { it.turn }
        val recorded = mutableListOf<RecordedLongBatch>()
        for (turn in 1..fixture.TURNS) {
            if (turn % fixture.INTERVAL == 0) recorded += recordBatch(driver, turn, ask)
            ops[turn]?.forEach { op -> driver.applyOp(op) }
        }
        return LongMemoryLog(model = model, turns = fixture.TURNS, batches = recorded)
    }

    private suspend fun recordBatch(
        driver: LongMemoryDriver,
        turn: Int,
        ask: suspend (system: String, user: String) -> String,
    ): RecordedLongBatch {
        val script = LongMemoryBatches.all().first { it.endTurn == turn }
        val extract = ask(ExtractPrompts.EXTRACT, script.dialogue)
        val digest = PhaseDigest.of(ExtractPrompts.EXTRACT, script.dialogue)
        val facts = ExtractParser.facts(extract, script.sourceMessageId)
        val (existing, update) = driver.integrate(facts)
        val indexed = driver.linkIndexed(existing, update)
        val listing = if (indexed.isEmpty()) "" else driver.linkListing(indexed)
        val linkOutput = if (listing.isEmpty()) "" else ask(ExtractPrompts.LINK, listing)
        val linkDigest = if (listing.isEmpty()) "" else PhaseDigest.of(ExtractPrompts.LINK, listing)
        if (linkOutput.isNotEmpty()) driver.applyLinks(indexed, linkOutput)
        driver.checkLockedConflict(turn)
        return RecordedLongBatch(turn, script.dialogue, extract, digest, listing, linkOutput, linkDigest)
    }
}
