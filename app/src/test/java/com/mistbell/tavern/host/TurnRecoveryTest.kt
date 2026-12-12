package com.mistbell.tavern.host

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

/**
 * 收尾时两件事不能出错。
 *
 * 取消是这一轮的主因：恢复写入再失败也不能换掉它。
 * 锦上添花的动作（抽取排队）失败只记原因，不让已经落库的回复变成失败。
 */
class TurnRecoveryTest {
    @Test
    fun aFailedRecoveryKeepsTheOriginalCancellation() =
        runTest {
            val original = CancellationException("玩家点了停止")
            var thrown: CancellationException? = null
            try {
                TurnRecovery.keepCancellation(original) { throw IllegalArgumentException("写不进去") }
            } catch (error: CancellationException) {
                thrown = error
            }

            assertSame(original, thrown)
            assertEquals(1, thrown?.suppressed?.size)
        }

    @Test
    fun aRecoveryFailureCaughtByKeepIsAlsoAttached() =
        runTest {
            val original = CancellationException("玩家点了停止")
            var thrown: CancellationException? = null
            try {
                TurnRecovery.keepCancellation(original) { throw IOException("库写不进去") }
            } catch (error: CancellationException) {
                thrown = error
            }

            assertSame(original, thrown)
            assertEquals(1, thrown?.suppressed?.size)
        }

    /** 恢复时抛任何异常都不能换掉原始取消。 */
    @Test
    fun anyRecoveryFailureKeepsTheOriginalCancellation() =
        runTest {
            val original = CancellationException("玩家点了停止")
            var thrown: CancellationException? = null
            try {
                TurnRecovery.keepCancellation(original) { throw NoSuchElementException("缺少记录") }
            } catch (error: CancellationException) {
                thrown = error
            }

            assertSame(original, thrown)
            assertEquals(1, thrown?.suppressed?.size)
        }

    @Test
    fun bestEffortReportsTheFailureInsteadOfThrowing() =
        runTest {
            val failure = TurnRecovery.bestEffort { throw IOException("库读不出来") }

            assertEquals("库读不出来", failure?.message)
        }

    @Test
    fun bestEffortReportsSuccessAsNoFailure() =
        runTest {
            assertNull(TurnRecovery.bestEffort { })
        }
}
