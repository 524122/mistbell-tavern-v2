package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.chat.BranchTree
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.repository.setActiveLeaf
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.host.SendRequest
import com.mistbell.tavern.host.TurnRecovery
import com.mistbell.tavern.host.TurnRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 分支操作要用的会话上下文。用 lambda 现读，换角色后不沿用旧值。 */
internal data class BranchSession(
    val conversationId: () -> Long,
    val characterId: () -> Long,
    val card: () -> CharacterCard,
)

/**
 * 分支操作：切到另一条路、回到选择点之前、重新生成。
 *
 * 从 [ChatViewModel] 拆出来，页面状态机才不超函数数阈值。
 * 切分支只改活跃叶，不删消息：原来那条路留在库里，随时能切回去。
 */
internal class ChatBranchFlow(
    private val state: MutableStateFlow<ChatUiState>,
    private val session: BranchSession,
    private val runner: TurnRunner,
    private val scope: CoroutineScope,
    private val refresh: suspend () -> Unit,
) {
    /** 这条会话的全部消息。路径与分叉点都从这里算。 */
    private var allMessages: List<MessageEntity> = emptyList()

    /** 消息表变了：重算当前路径和分叉点。 */
    suspend fun onMessages(messages: List<MessageEntity>) {
        allMessages = messages
        applyPath()
    }

    /** 切到另一条分支。目标是那条路上的消息，界面给的是分支末端。 */
    fun switchTo(messageId: Long) {
        scope.launch {
            val conversationId = session.conversationId()
            val target = BranchTree.tip(allMessages, messageId) ?: return@launch
            if (conversationId == 0L) return@launch
            if (!runner.host.chat.setActiveLeaf(conversationId, target.id)) return@launch
            applyPath()
            refresh()
            state.update { it.copy(branchNotice = BranchCopy.SWITCHED) }
        }
    }

    /**
     * 回到选择点之前。
     *
     * 叶节点移到分叉口的父消息：下一句话就是新的分支，原来那条路还留着。
     */
    fun rechoose(forkId: Long) {
        scope.launch {
            val conversationId = session.conversationId()
            if (conversationId == 0L) return@launch
            if (!runner.host.chat.setActiveLeaf(conversationId, forkId)) return@launch
            applyPath()
            refresh()
            state.update { it.copy(branchNotice = BranchCopy.RECHOSEN) }
        }
    }

    /**
     * 重新生成一条角色回复。
     *
     * 叶节点先退到玩家那句话，再沿它发一次：新回复是旧回复的兄弟，旧回复还在库里。
     * 不给 [targetId] 时重新生成最后一条。
     */
    fun regenerate(targetId: Long?) {
        scope.launch {
            val conversationId = session.conversationId()
            val input = regenerableInput(state.value.messages, targetId) ?: return@launch
            if (conversationId == 0L || state.value.sending || state.value.settling) return@launch
            if (!runner.host.chat.setActiveLeaf(conversationId, input.id)) return@launch
            applyPath()
            send(input, conversationId)
        }
    }

    /** 重新生成要沿用的那句玩家话。没有可重新生成的回复时给 null。 */
    private fun regenerableInput(
        path: List<MessageEntity>,
        targetId: Long?,
    ): MessageEntity? {
        val target = (targetId?.let { id -> path.firstOrNull { it.id == id } } ?: path.lastOrNull()) ?: return null
        val input = path.firstOrNull { it.id == target.parentId }
        return input?.takeIf { target.role == ASSISTANT && it.role == USER }
    }

    /** 沿玩家那句话重发一次。新回复挂在它下面，成为旧回复的兄弟。 */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun send(
        input: MessageEntity,
        conversationId: Long,
    ) {
        state.update { it.copy(sending = true, streamingText = "", error = null, branchNotice = null) }
        val outcome =
            try {
                runner.send(
                    SendRequest(
                        conversationId = conversationId,
                        characterId = session.characterId(),
                        card = session.card(),
                        text = input.content,
                        regenerateFromMessageId = input.id,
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
                val reason = error.message ?: REGENERATE_FAILED
                state.update { it.copy(sending = false, streamingText = "", error = reason) }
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
        applyPath()
    }

    /** 按当前活跃叶重算路径与分叉点。 */
    private suspend fun applyPath() {
        val leaf = runner.host.chat.conversation(session.conversationId())?.activeLeafMessageId
        val path = BranchTree.path(allMessages, leaf)
        state.update {
            it.copy(
                messages = path,
                branchPoints = BranchTree.points(allMessages, path),
                canRegenerate = regenerableInput(path, null) != null,
            )
        }
    }

    private companion object {
        const val REGENERATE_FAILED = "这条没能重新生成，稍后再试。"
        val ASSISTANT = MessageRole.ASSISTANT.storageValue
        val USER = MessageRole.USER.storageValue
    }
}
