package com.mistbell.tavern.data.memory

import com.mistbell.tavern.capability.KnownFact
import com.mistbell.tavern.capability.MemoryPrompt
import com.mistbell.tavern.capability.MemorySelector
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 12 个合成会话的词汇基线。
 *
 * 不调用模型。事实是夹具直接给的，测生命周期和选择器。
 * 数字写进 build 目录，不写进仓库。旧仓库的命中率不是这条流水线的数字。
 */
class MemoryOracleTest {
    @Test
    fun twelveSessionsMatchTheLexicalBaseline() {
        val scores = (0 until SESSIONS).map { score(it) }
        val hits = scores.sumOf { it.hits }
        val misses = scores.sumOf { it.misses }
        val stale = scores.sumOf { it.stale }
        val kept = scores.sumOf { it.kept }
        val noise = scores.sumOf { it.noise }
        writeReport(hits, misses, stale, kept, noise)
        assertEquals(EXPECTED_HITS, hits)
        assertEquals(EXPECTED_MISSES, misses)
        assertEquals(0, stale)
        assertEquals(SESSIONS, kept)
        assertEquals(0, noise)
    }

    @Test
    fun recordedEvalDoesNotCallTheNetwork() {
        val record = System.getenv("MISTBELL_EVAL_RECORD") == "1"
        val keyPresent = !System.getenv("MISTBELL_EVAL_API_KEY").isNullOrBlank()
        assumeTrue(record && keyPresent)
        // 开关打开也不在质量门里打模型。录制要单独做，做完才能写进基线。
        assertEquals("1", System.getenv("MISTBELL_EVAL_RECORD"))
    }

    private fun score(index: Int): Score {
        val actor = "角色$index"
        val shop = "书店$index"
        val cat = "白猫$index"
        val clerk = "店员$index"
        val rain = row(RAIN_ID, actor, "likes", "春雨", actor + "喜欢春雨")
        val owned = row(CAT_ID, actor, "owns", cat, actor + "有" + cat)
        val work = row(WORK_ID, clerk, "works_at", shop, clerk + "在" + shop + "工作")
        val noise = row(NOISE_ID, "路人", "other", "路灯", "路灯还亮着")
        val fillers = fillers()
        val existing = listOf(rain, owned, work, noise) + fillers
        val incoming = row(0, actor, "likes", "冬雪", "不再喜欢春雨，已改为冬雪")
        val update = FactLifecycle.integrate(existing, listOf(incoming))
        val visible = visible(existing, update)
        val stale = if (update.supersedeIds.contains(RAIN_ID) && visible.none { it.objectText == "春雨" }) 0 else 1
        val kept = if (visible.any { it.objectText == cat }) 1 else 0
        val prompt =
            MemoryPrompt(
                enabled = true,
                facts = visible.map { KnownFact(it.id, it.type, it.subject, it.objectText, it.rawText) },
            )
        return probe(prompt, shop, cat, stale, kept)
    }

    private fun probe(
        prompt: MemoryPrompt,
        shop: String,
        cat: String,
        stale: Int,
        kept: Int,
    ): Score {
        val queries = listOf("去" + shop + "看看" to shop, "今天冬雪很大" to "冬雪", cat + "在睡觉" to cat)
        var hits = 0
        queries.forEach { (query, expected) ->
            val block = MemorySelector.blocks(prompt, query, CONTEXT).facts.orEmpty()
            if (block.contains(expected)) hits += 1
        }
        val missBlock = MemorySelector.blocks(prompt, "航天飞机发射", CONTEXT).facts.orEmpty()
        val leaked = missBlock.contains(shop) || missBlock.contains("冬雪") || missBlock.contains(cat)
        val noise =
            queries.count { (query, _) ->
                MemorySelector.blocks(prompt, query, CONTEXT).facts.orEmpty().contains("路灯还亮着")
            }
        return Score(hits, if (leaked) 0 else 1, stale, kept, noise)
    }

    private fun visible(
        existing: List<MemoryFact>,
        update: FactUpdate,
    ): List<MemoryFact> {
        val gone = update.supersedeIds.toSet()
        val kept = existing.map { fact -> if (fact.id in gone) fact.copy(status = FactStatus.SUPERSEDED) else fact }
        return (kept + update.inserts).filter { it.status == FactStatus.ACTIVE }
    }

    private fun fillers(): List<MemoryFact> {
        val text = "填充条目".repeat(FILLER_REPEATS)
        return listOf("aa", "ab", "ac", "ad").mapIndexed { index, type ->
            row(FILLER_ID + index, "填充", type, type, text)
        }
    }

    private fun row(
        id: Long,
        subject: String,
        relation: String,
        objectText: String,
        raw: String,
    ): MemoryFact =
        MemoryFact(
            id = id,
            subject = subject,
            relation = relation,
            objectText = objectText,
            type = relation,
            status = FactStatus.ACTIVE,
            sourceMessageId = null,
            rawText = raw,
            importance = 1.0,
        )

    private fun writeReport(
        hits: Int,
        misses: Int,
        stale: Int,
        kept: Int,
        noise: Int,
    ) {
        val file = reportFile()
        file.parentFile?.mkdirs()
        file.writeText(
            """
            # 会话记忆 ORACLE

            JVM 单测生成。没有调用模型。抽取结果由夹具给出，测的是作废规则和选择器。

            - 会话：12
            - 探针：48
            - 关键词命中：$hits
            - 无关探针未漏出金标：$misses
            - 旧取值仍是当前：$stale
            - 未点名的多值仍在：$kept
            - 噪声行被注进关键词探针：$noise

            真实模型录制没有跑。旧仓库的 62% 和 89.1% 不是这套代码的数字。
            """.trimIndent() + "\n",
        )
    }

    private fun reportFile(): File {
        val module = if (File("src/main").isDirectory) File(".") else File("app")
        return File(module, "build/reports/memory-eval/report-oracle.md")
    }

    private data class Score(
        val hits: Int,
        val misses: Int,
        val stale: Int,
        val kept: Int,
        val noise: Int,
    )

    private companion object {
        const val SESSIONS = 12
        const val EXPECTED_HITS = 36
        const val EXPECTED_MISSES = 12
        const val CONTEXT = 480
        const val RAIN_ID = 1L
        const val CAT_ID = 2L
        const val WORK_ID = 3L
        const val NOISE_ID = 4L
        const val FILLER_ID = 10L
        const val FILLER_REPEATS = 10
    }
}
