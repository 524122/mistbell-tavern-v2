package com.mistbell.tavern.host

import com.mistbell.tavern.data.play.EmptyPlayStore
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.data.repository.ActionRecorder
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.EmptyActionRecorder
import com.mistbell.tavern.data.repository.ImmediateTransactions
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.TransactionRunner
import com.mistbell.tavern.data.repository.WorldBookRepository
import okhttp3.OkHttpClient

/**
 * 回合要用的依赖。
 *
 * 收成一个对象，是为了让 ViewModel 和回合外壳的构造参数停在阈值内。
 * 外壳是唯一做副作用的地方：写库、调模型、排队抽取。
 */
data class TurnHost(
    val chat: ChatRepository,
    val providers: ProviderRepository,
    val books: WorldBookRepository,
    val settings: SettingsRepository,
    val memories: MemoryRepository,
    val bindings: BindingRepository,
    val ledgers: LedgerRepository,
    val httpClient: OkHttpClient,
    val play: PlayStore = EmptyPlayStore,
    /** 规则行动记录落在单独的接口上，PlayStore 的函数数才不超阈值。 */
    val actionLog: ActionRecorder = EmptyActionRecorder,
    /**
     * 一轮里的多次写入要一起提交。
     *
     * 助手消息、账本和判定确认断在半路，会留下「历史里有结果句、判定却还挂着」的状态，
     * 下一轮就讲第二遍。假 DAO 没有数据库，单测用直接执行的实现。
     */
    val transactions: TransactionRunner = ImmediateTransactions,
)
