package com.mistbell.tavern.host

import com.mistbell.tavern.core.Digest
import com.mistbell.tavern.core.Ledger
import com.mistbell.tavern.core.LedgerBody
import com.mistbell.tavern.core.LedgerEntry
import com.mistbell.tavern.core.Ledgers
import com.mistbell.tavern.core.Phase
import com.mistbell.tavern.core.PhaseDigest
import com.mistbell.tavern.core.Slot
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.memory.BranchFacts
import com.mistbell.tavern.data.memory.ExtractParser
import com.mistbell.tavern.data.memory.ExtractPrompts
import com.mistbell.tavern.data.memory.FactLifecycle
import com.mistbell.tavern.data.memory.FactLinks
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.FactUpdate
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.data.prompt.TokenEstimator
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.network.LlmClient
import com.mistbell.tavern.network.LlmMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** 过期批次保护：批次里的消息必须都还在这条会话当前的活跃路径上。 */
private fun onActivePath(
    job: ExtractJob,
    activeIds: Set<Long>,
): Boolean = job.batch.isNotEmpty() && job.batch.all { it.id in activeIds }

/** 一次抽取要看的那一批消息。对照失败不能把已经作废的结果再改回去。 */
data class ExtractJob(
    val conversationId: Long,
    val batch: List<MessageEntity>,
    val turnId: Long,
    val onDone: suspend () -> Unit,
)

/**
 * 回复落库之后再抽取。
 *
 * 单独的协程里跑，不占着「发送中」。失败只吞掉，不回写成聊天错误。
 * 同一会话串行：上一批还没写完就开下一批，作废会打在过时的列表上。
 */
class PhaseExtractor(
    private val host: TurnHost,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
) {
    private val locks = ConcurrentHashMap<Long, Mutex>()

    fun enqueue(job: ExtractJob) {
        scope.launch {
            val failure =
                runCatching {
                    locks.getOrPut(job.conversationId) { Mutex() }.withLock { run(job) }
                }.exceptionOrNull()
            val callback = runCatching { job.onDone() }.exceptionOrNull()
            val thrown = failure ?: callback
            if (thrown is CancellationException) throw thrown
            if (thrown is Error) throw thrown
        }
    }

    private suspend fun run(job: ExtractJob) {
        val client = clientOrNull() ?: return
        // 过期批次：入队后切分支、回退或重新生成，批次里已有消息不在活跃路径上。
        if (onActivePath(job, activeIdsOf(job))) {
            // 这是抽取开始时的快照。等模型的这段时间里玩家可能把某条锁上。
            // 作废只改库里仍是 active 的行，不会按这份旧快照把锁拆掉。
            val existing = host.memories.listAll(job.conversationId)
            val extracted = askExtract(client, job)
            val activeIds = activeIdsOf(job)
            if (onActivePath(job, activeIds)) {
                val update = FactLifecycle.integrate(existing, extracted, activeIds)
                host.memories.applyLifecycle(job.conversationId, update)
                askLink(client, job, existing, update)
            }
        }
    }

    private suspend fun activeIdsOf(job: ExtractJob): Set<Long> {
        return host.chat.listActivePath(job.conversationId).map { it.id }.toSet()
    }

    private suspend fun clientOrNull(): LlmClient? {
        val provider = host.providers.firstEnabled()
        val key = provider?.let { host.providers.apiKey(it.id) }?.takeIf { it.isNotBlank() }
        return if (provider != null && key != null) {
            LlmClient(host.httpClient, provider.baseUrl, provider.model, key)
        } else {
            null
        }
    }

    private suspend fun askExtract(
        client: LlmClient,
        job: ExtractJob,
    ): List<MemoryFact> {
        val dialogue =
            job.batch.joinToString("\n") { message ->
                StoryOptions.dialogueLine(message.role, message.content)
            }
        val output =
            ModelText.collect(
                client,
                listOf(
                    LlmMessage(PromptRoles.SYSTEM, ExtractPrompts.EXTRACT),
                    LlmMessage(PromptRoles.USER, dialogue),
                ),
            )
        save(job, ledgerOf(Phase.EXTRACT, ExtractPrompts.EXTRACT, dialogue, output))
        // 批次已是活跃路径。来源用其中最后一条用户消息，不能再去整表里找。
        val sourceId = job.batch.lastOrNull { it.role == MessageRole.USER.storageValue }?.id
        return ExtractParser.facts(output, sourceId)
    }

    private suspend fun askLink(
        client: LlmClient,
        job: ExtractJob,
        existing: List<MemoryFact>,
        update: FactUpdate,
    ) {
        val activeIds = activeIdsOf(job)
        val facts =
            indexed(existing, update).filter { fact ->
                BranchFacts.keeps(fact.sourceMessageId, activeIds)
            }
        if (facts.isEmpty()) return
        val lines =
            facts.mapIndexed { index, fact ->
                index.toString() + ". " + fact.subject + " " + fact.relation + " " + fact.objectText
            }
        val listing = lines.joinToString("\n")
        val output =
            ModelText.collect(
                client,
                listOf(
                    LlmMessage(PromptRoles.SYSTEM, ExtractPrompts.LINK),
                    LlmMessage(PromptRoles.USER, listing),
                ),
            )
        if (!onActivePath(job, activeIdsOf(job))) return
        save(job, ledgerOf(Phase.LINK, ExtractPrompts.LINK, listing, output))
        host.memories.supersede(FactLinks.supersedeIds(facts, output))
    }

    private suspend fun save(
        job: ExtractJob,
        ledger: Ledger,
    ) {
        host.ledgers.save(job.conversationId, job.turnId, ledger, null, clock())
    }

    private fun indexed(
        existing: List<MemoryFact>,
        update: FactUpdate,
    ): List<MemoryFact> {
        val superseded = update.supersedeIds.toSet()
        val kept =
            existing.map { fact ->
                if (fact.id in superseded) fact.copy(status = FactStatus.SUPERSEDED) else fact
            }
        return (kept + update.inserts).filter { fact ->
            fact.status == FactStatus.ACTIVE || fact.status == FactStatus.LOCKED
        }
    }

    private fun ledgerOf(
        phase: Phase,
        system: String,
        user: String,
        output: String,
    ): Ledger {
        val prompt = system + "\n" + user
        val entries = listOf(entry("提示", prompt), entry("输出", output))
        return Ledgers.of(phase, PhaseDigest.of(system, user), entries)
    }

    private fun entry(
        label: String,
        text: String,
    ): LedgerEntry =
        LedgerEntry(
            slot = Slot.SYSTEM.name,
            label = label,
            kind = "SYSTEM",
            body =
                LedgerBody(
                    decision = Ledgers.INCLUDED,
                    tokens = TokenEstimator.estimate(text),
                    textHash = Digest.sha256(text),
                    messageId = null,
                    text = text,
                    source = "会话记忆",
                ),
        )
}
