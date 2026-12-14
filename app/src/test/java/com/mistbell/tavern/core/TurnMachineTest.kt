package com.mistbell.tavern.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 回合状态机：非法事件停在原地，取消也要能进入落库。 */
class TurnMachineTest {
    @Test
    fun startPersistsTheUserMessage() {
        val step = TurnMachine.reduce(TurnState.Idle, TurnEvent.Start("digest"))

        assertEquals(TurnState.Assembled("digest"), step.state)
        assertEquals(listOf(Effect.PERSIST_USER), step.effects)
    }

    @Test
    fun callModelStartsStreaming() {
        val step = TurnMachine.reduce(TurnState.Assembled("digest"), TurnEvent.CallModel)

        assertEquals(TurnState.Streaming(""), step.state)
        assertEquals(listOf(Effect.CALL_MODEL), step.effects)
    }

    @Test
    fun chunksAppendAndFinishDoesNotPersistYet() {
        val streaming = TurnMachine.reduce(TurnState.Streaming("你"), TurnEvent.Chunk("好"))
        val settled = TurnMachine.reduce(streaming.state, TurnEvent.Finish("done"))

        assertEquals(TurnState.Streaming("你好"), streaming.state)
        assertTrue(streaming.effects.isEmpty())
        assertEquals(TurnState.Settled("done"), settled.state)
        assertTrue(settled.effects.isEmpty())
    }

    @Test
    fun persistWritesReplyLedgerAndQueuesExtract() {
        val step = TurnMachine.reduce(TurnState.Settled("cancelled"), TurnEvent.Persist)

        assertEquals(TurnState.Idle, step.state)
        assertEquals(
            listOf(Effect.PERSIST_ASSISTANT, Effect.PERSIST_LEDGER, Effect.ENQUEUE_PHASE),
            step.effects,
        )
    }

    @Test
    fun finishBeforeTheModelStillSettles() {
        val step = TurnMachine.reduce(TurnState.Assembled("digest"), TurnEvent.Finish("cancelled"))

        assertEquals(TurnState.Settled("cancelled"), step.state)
        assertTrue(step.effects.isEmpty())
    }

    @Test
    fun unknownEventKeepsTheCurrentState() {
        val assembled = TurnMachine.reduce(TurnState.Assembled("digest"), TurnEvent.Persist)
        val settled = TurnMachine.reduce(TurnState.Settled("done"), TurnEvent.Chunk("x"))

        assertEquals(TurnState.Assembled("digest"), assembled.state)
        assertTrue(assembled.effects.isEmpty())
        assertEquals(TurnState.Settled("done"), settled.state)
        assertTrue(settled.effects.isEmpty())
    }
}
