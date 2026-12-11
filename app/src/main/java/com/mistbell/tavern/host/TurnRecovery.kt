package com.mistbell.tavern.host

import android.database.SQLException
import com.mistbell.tavern.data.local.entity.MessageEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 一轮收尾时的恢复与错误映射。
 *
 * 恢复写入和最终回读都可能再失败：这时只当这一轮没存成，不能让异常穿过 [TurnRunner.send]——
 * 界面只捕获取消，漏出去的异常会当场把应用带崩。取消要原样抛回去，不能被当成保存失败吞掉。
 */
internal object TurnRecovery {
    /** 留下已经读到的半截回复，返回保存自己失败的原因；存下来了就是空。 */
    suspend fun keep(save: suspend () -> Unit): Throwable? {
        return try {
            withContext(NonCancellable) { save() }
            null
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            error
        } catch (error: IllegalStateException) {
            error
        } catch (error: SQLException) {
            error
        }
    }

    /** 回读这一轮的消息，给溯源用。 */
    suspend fun readBack(
        host: TurnHost,
        conversationId: Long,
    ): Result<List<MessageEntity>> {
        return try {
            Result.success(host.chat.listMessages(conversationId))
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        } catch (error: SQLException) {
            Result.failure(error)
        }
    }

    /** 界面要显示的原因。异常自己没带消息时用调用方给的通用说法。 */
    fun reason(
        failure: Throwable?,
        fallback: String,
    ): String = failure?.message?.takeIf { it.isNotBlank() } ?: fallback
}
