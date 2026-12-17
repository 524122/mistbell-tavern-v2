package com.mistbell.tavern.host

import com.mistbell.tavern.data.local.entity.MessageEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 一轮收尾时的恢复与错误映射。
 *
 * 恢复写入和最终回读都可能再失败：这时只当这一轮没存成，不能让异常穿过 [TurnRunner.send]——
 * 界面只捕获取消，漏出去的异常会当场把应用带崩。取消要原样抛回去，不能被当成保存失败吞掉。
 */
internal object TurnRecovery {
    /**
     * 留下已经读到的半截回复，返回保存自己失败的原因；存下来了就是空。
     *
     * 除了取消，什么异常都要接住：界面只捕获取消，漏出去的异常会当场把应用带崩。
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun keep(save: suspend () -> Unit): Throwable? {
        return try {
            withContext(NonCancellable) { save() }
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            error
        }
    }

    /**
     * 回读这一轮的消息，给溯源用。回读失败也不能让异常穿出去。
     *
     * 取消不能收成失败，但也不能原样抛一条普通取消：界面会把它当成用户消息还没落库。
     * [userSaved] 由调用方按这次回读前的写入结果传进来。
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun readBack(
        host: TurnHost,
        conversationId: Long,
        userSaved: Boolean,
    ): Result<List<MessageEntity>> {
        return try {
            Result.success(host.chat.listMessages(conversationId))
        } catch (error: CancellationException) {
            throw stopped(error, userSaved)
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /**
     * 取消是这一轮的主因：恢复写入再失败也不能换掉它。
     *
     * 恢复的异常附在取消上一起抛出去，调用方收到的仍然是原来那个取消。
     * 界面靠取消收尾，换成别的异常就会把玩家点的停止当成保存失败。
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun keepCancellation(
        error: CancellationException,
        save: suspend () -> Unit,
    ): Nothing {
        val failure =
            try {
                keep { save() }
            } catch (recovery: Exception) {
                // 这里要接住的是任何恢复异常：漏一种，原始取消就换成了别的异常。
                error.addSuppressed(recovery)
                null
            }
        // keep 自己接住的失败也要附上去：取消是主因，但恢复没成的事得留个记录。
        failure?.let { error.addSuppressed(it) }
        throw error
    }

    /**
     * 锦上添花的动作：失败只记原因，不让整轮失败。
     *
     * 抽取排队就属于这种：回复已经落库，抽取排不上不能报成「回复没存下来」。
     * 取消照旧抛出去，不能被当成失败吞掉。
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun bestEffort(block: suspend () -> Unit): Throwable? {
        return try {
            block()
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            error
        }
    }

    /** 取消交给调用方时统一包成 [SendStopped]：已经是它就不重复包，否则补上消息落库与否。 */
    fun stopped(
        error: CancellationException,
        userSaved: Boolean,
    ): SendStopped = error as? SendStopped ?: SendStopped(userSaved = userSaved, cause = error)

    /** 界面要显示的原因。异常自己没带消息时用调用方给的通用说法。 */
    fun reason(
        failure: Throwable?,
        fallback: String,
    ): String = failure?.message?.takeIf { it.isNotBlank() } ?: fallback
}
