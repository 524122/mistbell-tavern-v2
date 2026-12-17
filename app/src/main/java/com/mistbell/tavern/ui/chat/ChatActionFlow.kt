package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.scene.ActionCopy
import com.mistbell.tavern.capability.scene.ActionOffer
import com.mistbell.tavern.capability.scene.ActionResult
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.host.ActionExecution
import com.mistbell.tavern.host.ActionExecutor
import com.mistbell.tavern.host.ActionRequest
import com.mistbell.tavern.host.NarrateRequest
import com.mistbell.tavern.host.TurnRecovery
import com.mistbell.tavern.host.TurnRunner
import com.mistbell.tavern.host.narrate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 点一次行动时的会话上下文。用 lambda 现读，切角色或换会话后不沿用旧值。 */
internal data class ActionSession(
    val conversationId: () -> Long,
    val characterId: () -> Long,
    val card: () -> CharacterCard,
)

/**
 * 规则行动的结算与后续叙述。从 [ChatViewModel] 拆出来，页面状态机才不超函数数阈值。
 *
 * 结算在事务里一次落库；叙述在事务外另起一轮，失败不回滚结算，只提示结果已保留。
 * 令牌过期或行动不可用时只提示已刷新，不指出隐藏前提。
 */
internal class ChatActionFlow(
    private val state: MutableStateFlow<ChatUiState>,
    private val session: ActionSession,
    private val runner: TurnRunner,
    private val refresh: suspend () -> Unit,
) {
    private val actions = ActionExecutor(runner.host.chat, runner.host.play, runner.host.actionLog)

    @Suppress("TooGenericExceptionCaught")
    suspend fun run(offer: ActionOffer) {
        val result =
            try {
                settle(offer)
            } catch (cancelled: CancellationException) {
                state.update { it.copy(settling = false) }
                throw cancelled
            } catch (error: Exception) {
                state.update { it.copy(settling = false, error = error.message ?: PLAY_FAILED) }
                null
            }
        if (result != null) narrate(result)
    }

    private suspend fun settle(offer: ActionOffer): ActionResult? {
        val request = ActionRequest(session.conversationId(), offer.actionId, offer.token)
        return when (val outcome = actions.execute(request)) {
            is ActionExecution.Applied -> {
                refresh()
                val notice = revealNotice(outcome.result)
                state.update { it.copy(settling = false, playNotice = notice) }
                outcome.result
            }
            is ActionExecution.Rejected -> {
                refresh()
                state.update { it.copy(settling = false, playNotice = ActionCopy.STALE) }
                null
            }
            is ActionExecution.Failed -> {
                refresh()
                state.update { it.copy(settling = false, error = outcome.reason) }
                null
            }
        }
    }

    private suspend fun revealNotice(result: ActionResult): String? {
        val keys = runner.host.play.read(session.conversationId()).scene.keys
        val labels =
            result.reveals.mapNotNull { path ->
                keys.firstOrNull { it.path == path }?.let(BuiltInPlay::label)
            }
        return labels.takeIf { it.isNotEmpty() }?.let(ActionCopy::revealed)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun narrate(result: ActionResult) {
        state.update { it.copy(sending = true, streamingText = "", error = null) }
        val outcome =
            try {
                runner.narrate(
                    NarrateRequest(
                        conversationId = session.conversationId(),
                        characterId = session.characterId(),
                        card = session.card(),
                        actionMessageId = result.settlementId,
                    ),
                    onExtracted = { refresh() },
                ) { partial ->
                    state.update { it.copy(streamingText = StoryOptions.parse(partial).prose) }
                }
            } catch (cancelled: CancellationException) {
                state.update { it.copy(sending = false, streamingText = "") }
                TurnRecovery.keepCancellation(cancelled) { refresh() }
                return
            } catch (error: Exception) {
                state.update { it.copy(sending = false, streamingText = "", error = error.message ?: PLAY_FAILED) }
                refresh()
                return
            }
        state.update {
            it.copy(
                sending = false,
                streamingText = "",
                error = outcome.error,
                trace = outcome.trace ?: it.trace,
            )
        }
        refresh()
        val pending = state.value.checkPending
        if (outcome.error != null || (result.check != null && pending)) {
            state.update { it.copy(playNotice = ActionCopy.RESULT_KEPT) }
        }
    }

    private companion object {
        const val PLAY_FAILED = "这一步没能完成，稍后再试。"
    }
}
