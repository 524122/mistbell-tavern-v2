package com.mistbell.tavern.core

/** 宿主才能执行的副作用。核心只把它们列出来。 */
enum class Effect {
    PERSIST_USER,
    CALL_MODEL,
    PERSIST_ASSISTANT,
    PERSIST_LEDGER,
    ENQUEUE_PHASE,
}

sealed class TurnState {
    data object Idle : TurnState()

    data class Assembled(
        val digest: String,
    ) : TurnState()

    data class Streaming(
        val partial: String,
    ) : TurnState()

    data class Settled(
        val outcome: String,
    ) : TurnState()
}

sealed class TurnEvent {
    data class Start(
        val digest: String,
    ) : TurnEvent()

    data object CallModel : TurnEvent()

    data class Chunk(
        val text: String,
    ) : TurnEvent()

    /** outcome 用 done / failed / cancelled。取消也要落已收到的片段。 */
    data class Finish(
        val outcome: String,
    ) : TurnEvent()

    data object Persist : TurnEvent()
}

data class TurnStep(
    val state: TurnState,
    val effects: List<Effect>,
)

/**
 * 回合状态机。同一输入同一转移，不读时钟，也不碰数据库。
 */
object TurnMachine {
    fun reduce(
        state: TurnState,
        event: TurnEvent,
    ): TurnStep =
        when (state) {
            is TurnState.Idle -> fromIdle(event)
            is TurnState.Assembled -> fromAssembled(state, event)
            is TurnState.Streaming -> fromStreaming(state, event)
            is TurnState.Settled -> fromSettled(state, event)
        }

    private fun fromIdle(event: TurnEvent): TurnStep {
        val start = event as? TurnEvent.Start ?: return stay(TurnState.Idle)
        return TurnStep(TurnState.Assembled(start.digest), listOf(Effect.PERSIST_USER))
    }

    private fun fromAssembled(
        state: TurnState.Assembled,
        event: TurnEvent,
    ): TurnStep =
        when (event) {
            is TurnEvent.CallModel -> TurnStep(TurnState.Streaming(""), listOf(Effect.CALL_MODEL))
            is TurnEvent.Finish -> TurnStep(TurnState.Settled(event.outcome), emptyList())
            else -> stay(state)
        }

    private fun fromStreaming(
        state: TurnState.Streaming,
        event: TurnEvent,
    ): TurnStep =
        when (event) {
            is TurnEvent.Chunk -> TurnStep(TurnState.Streaming(state.partial + event.text), emptyList())
            is TurnEvent.Finish -> TurnStep(TurnState.Settled(event.outcome), emptyList())
            else -> stay(state)
        }

    private fun fromSettled(
        state: TurnState.Settled,
        event: TurnEvent,
    ): TurnStep {
        if (event !is TurnEvent.Persist) return stay(state)
        return TurnStep(
            TurnState.Idle,
            listOf(Effect.PERSIST_ASSISTANT, Effect.PERSIST_LEDGER, Effect.ENQUEUE_PHASE),
        )
    }

    private fun stay(state: TurnState): TurnStep = TurnStep(state, emptyList())
}
