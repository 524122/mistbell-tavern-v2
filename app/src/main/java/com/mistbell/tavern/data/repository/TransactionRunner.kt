package com.mistbell.tavern.data.repository

import androidx.room.RoomDatabase
import androidx.room.withTransaction

/**
 * 把一次导入里的多次写入包在一起。
 *
 * 假 DAO 没有数据库，单测用直接执行的实现。真机用 [RoomTransactionRunner]：
 * 进程在提交前被杀掉时，SQLite 会在下次打开库时丢掉未提交的写入。
 */
interface TransactionRunner {
    suspend operator fun <T> invoke(block: suspend () -> T): T
}

class RoomTransactionRunner(private val database: RoomDatabase) : TransactionRunner {
    override suspend fun <T> invoke(block: suspend () -> T): T = database.withTransaction(block)
}

/** 单测缺省：假 DAO 没有真正的数据库事务，每次调用自己就落地。 */
internal object ImmediateTransactions : TransactionRunner {
    override suspend fun <T> invoke(block: suspend () -> T): T = block()
}
