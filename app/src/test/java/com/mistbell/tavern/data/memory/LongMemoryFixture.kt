package com.mistbell.tavern.data.memory

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole

/** 一条合成事实；ORACLE 模式直接交给生命周期，不经过模型。 */
data class LongFact(
    val subject: String,
    val relation: String,
    val objectText: String,
    val raw: String,
    val type: String = relation,
    val importance: Double = 0.6,
)

data class PlannedLongFact(
    val turn: Int,
    val fact: LongFact,
)

enum class LongStoreOpKind { LOCK, UNLOCK, RESTART }

data class LongStoreOp(
    val turn: Int,
    val kind: LongStoreOpKind,
    val subject: String = "",
    val relation: String = "",
    val objectText: String = "",
)

enum class LongProbeKind { INDIRECT, STALE }

/** 探针：expected 是希望进入记忆块的取值；oldLines 是不该再回潮的旧事实行。 */
data class LongProbe(
    val turn: Int,
    val query: String,
    val expected: List<String>,
    val kind: LongProbeKind,
    val oldLines: List<String> = emptyList(),
    val staleTerms: List<String> = emptyList(),
)

data class LongBranchScenario(
    val parentId: Long,
    val messages: List<MessageEntity>,
    val keyFact: LongFact,
    val keySourceId: Long,
    val query: String,
    val keyTerm: String,
    val leafCommon: Long,
    val leafA: Long,
    val leafRegenerated: Long,
)

/**
 * 132 轮（每轮一条用户消息 + 一条助手回复）的长会话夹具。
 *
 * 全部内容合成、确定性生成；不调用模型。第 3 轮埋早期偏好，之后是改口、取消偏好、
 * 多值宠物、锁定冲突、重复事实与 24 条长环境噪声，后半段放探针。
 * 第 60 轮后另开分支 A（捡到铜钥匙）与重生成分支 B'，验证分支隔离。
 */
object LongMemoryFixture {
    const val TURNS = 132
    const val CONTEXT_TOKENS = 2048
    const val USER_NAME = "旅人"
    const val INTERVAL = 3

    private val LIN_OLD_LINES =
        listOf(
            "林岚喜欢春雨",
            "林岚不再喜欢春雨，已改为冬雪",
            "林岚不再喜欢冬雪，已改为秋天",
        )

    private val NOISE_TURNS =
        listOf(2, 5, 8, 11, 13, 17, 20, 23, 25, 28, 29, 31, 32, 34, 35, 37, 38, 40, 41, 43, 44, 46, 47, 49)

    private val LAMP_TURNS = listOf(42, 45, 48, 51, 54)

    private val NOISE_RAWS =
        listOf(
            "窗外的雨丝斜斜打在青石板上，屋檐滴水连成一线",
            "炉子里的炭火偶尔爆出细小的火星，暖意慢慢散开",
            "街角那盏灯笼被风吹得轻轻摇晃，影子在墙上起伏",
            "书页边缘已经卷起，翻动时发出细碎的沙沙声",
            "远处传来几声犬吠，很快又被雨声盖了过去",
            "木楼梯在脚下吱呀作响，像是有人在楼上走动",
            "茶壶嘴冒着白气，在桌面上留下一圈浅浅的水印",
            "门缝里钻进来一股潮气，带着泥土和青草的味道",
            "墙上的挂钟慢吞吞地走着，每到整点会轻轻一响",
            "院子里的积水映着灯火，被雨点敲出一圈圈波纹",
            "屋梁上的灰尘在灯光里浮沉，像一层薄薄的雾",
            "隔壁传来碗筷碰撞的声音，夹杂着几句听不清的交谈",
            "夜风顺着窗缝钻进来，把桌上的纸吹得翻了一页",
            "货架深处堆着落灰的木箱，标签已经褪了颜色",
            "一只飞蛾绕着灯罩打转，撞得灯罩发出细小的响声",
            "巷口卖汤面的人收了摊，推着车慢慢走远了",
            "雨停了一会儿，屋檐还在滴滴答答地往下落水",
            "台阶上的青苔湿滑，踩上去要格外小心",
            "窗台上的陶盆里种着一株薄荷，叶子被雨水洗得发亮",
            "柜台上摆着一只旧算盘，珠子被人摸得圆润发亮",
            "屋外的水沟涨了些水，漂着几片打旋的落叶",
            "远处的山影藏在雾气里，看不出清楚轮廓",
            "楼下有人轻声哼着调子，走到巷子尽头就听不见了",
            "墙角的竹篮里放着几把旧伞，伞骨有些歪了",
        )

    val card: CharacterCard =
        CharacterCard(
            name = "林岚",
            description = "旧铺子的看店人，记性很好。",
            personality = "话少而温和。",
            scenario = "雨夜的旧铺子。",
            systemPrompt = "保持安静、克制的叙述。",
            exampleMessage = "「要进门，还是在檐下躲雨？」",
            postHistoryInstructions = "不要替旅人做决定。",
        )

    val worldBook: WorldBook =
        WorldBook(
            name = "铺子杂记",
            entries =
                listOf(
                    WorldBookEntry(
                        uid = 1,
                        content = "铺子里记着来往客人的琐事，不替谁下结论。",
                        keys = listOf("季节", "宠物", "做事", "钥匙", "老物件", "饮品"),
                    ),
                ),
        )

    val facts: List<PlannedLongFact> = buildFacts()

    val probes: List<LongProbe> =
        listOf(
            LongProbe(82, "我家里现在有哪些宠物？", listOf("白猫", "黑狗"), LongProbeKind.INDIRECT),
            LongProbe(88, "什么样的季节最能让我开心？", listOf("冬天"), LongProbeKind.INDIRECT),
            stale(
                96,
                "林岚现在还有喜欢的季节吗？",
                listOf("什么季节都不喜欢"),
            ),
            stale(102, "林岚现在还喜欢春雨吗？", listOf("什么季节都不喜欢")),
            stale(108, "我现在是在码头做事吗？", listOf("书店"), listOf("旅人在码头做事"), listOf("码头")),
            LongProbe(114, "我靠什么营生？", listOf("书店"), LongProbeKind.INDIRECT),
            LongProbe(120, "我总把哪件老物件放在口袋里？", listOf("旧怀表"), LongProbeKind.INDIRECT),
            LongProbe(124, "我在铺子里通常坐在哪儿？", listOf("靠窗的位置"), LongProbeKind.INDIRECT),
            LongProbe(128, "我平常端在手里的是什么饮品？", listOf("桂花茶"), LongProbeKind.INDIRECT),
        )

    val ops: List<LongStoreOp> =
        listOf(
            LongStoreOp(14, LongStoreOpKind.LOCK, "旅人", "works_at", "码头"),
            LongStoreOp(26, LongStoreOpKind.RESTART),
            LongStoreOp(27, LongStoreOpKind.UNLOCK, "旅人", "works_at", "码头"),
        )

    val branch: LongBranchScenario = buildBranch()

    val mainLeafId: Long = (TURNS * 2).toLong()

    fun mainMessages(): List<MessageEntity> =
        (1..TURNS).flatMap { turn ->
            val userText = userText(turn)
            listOf(
                message(turn * 2 - 1, MessageRole.USER, userText, parent = parentOfUser(turn)),
                message(turn * 2, MessageRole.ASSISTANT, assistantText(turn), parent = (turn * 2 - 1).toLong()),
            )
        }

    private fun stale(
        turn: Int,
        query: String,
        expected: List<String>,
        oldLines: List<String> = LIN_OLD_LINES,
        staleTerms: List<String> = listOf("春雨", "冬雪", "秋天"),
    ): LongProbe = LongProbe(turn, query, expected, LongProbeKind.STALE, oldLines, staleTerms)

    private fun userText(turn: Int): String {
        probeQuery(turn)?.let { return it }
        return userLines()[turn] ?: FILLER_USER[(turn - 1) % FILLER_USER.size]
    }

    private fun probeQuery(turn: Int): String? = probes.firstOrNull { it.turn == turn }?.query

    private fun assistantText(turn: Int): String {
        if (probeQuery(turn) != null) return "嗯，我想想。"
        return userLines()[turn]?.let { REPLY_TO_FACT } ?: FILLER_ASSISTANT[(turn - 1) % FILLER_ASSISTANT.size]
    }

    private fun parentOfUser(turn: Int): Long? = if (turn == 1) null else (turn * 2 - 2).toLong()

    private fun message(
        id: Int,
        role: MessageRole,
        content: String,
        parent: Long?,
    ): MessageEntity =
        MessageEntity(
            id = id.toLong(),
            conversationId = 1L,
            role = role.storageValue,
            content = content,
            createdAt = id.toLong(),
            parentId = parent,
        )

    private fun userLines(): Map<Int, String> =
        mapOf(
            3 to "我最喜欢下雪的冬天。",
            4 to "我又想起自己最喜欢下雪的冬天。",
            6 to "我养了一只白猫，叫团子。",
            7 to "我又说了一遍，我养了一只白猫，叫团子。",
            9 to "后来我又养了一只黑狗，叫墨墨。",
            10 to "我随身带着一块旧怀表。",
            12 to "我在码头做事。",
            15 to "林岚说她喜欢春雨。",
            16 to "我平时最爱喝桂花茶。",
            18 to "不过林岚不再喜欢春雨了，已改为冬雪。",
            19 to "我总爱挑靠窗的位置坐。",
            21 to "林岚连冬雪也不喜欢了，改喜欢秋天。",
            22 to "我不在码头干了，现在在书店帮工。",
            24 to "林岚说现在什么季节都不喜欢，取消了偏好。",
            30 to "我还在书店帮工，已经不去码头了。",
        )

    private fun buildFacts(): List<PlannedLongFact> {
        val main =
            listOf(
                planned(3, "旅人", "likes", "下雪的冬天", "旅人最喜欢下雪的冬天"),
                planned(4, "旅人", "likes", "下雪的冬天", "旅人最喜欢下雪的冬天"),
                planned(6, "旅人", "owns", "白猫", "旅人养了一只白猫"),
                planned(7, "旅人", "owns", "白猫", "旅人养了一只白猫"),
                planned(9, "旅人", "owns", "黑狗", "旅人又养了一只黑狗"),
                planned(10, "旅人", "keeps", "旧怀表", "旅人随身带着一块旧怀表"),
                planned(12, "旅人", "works_at", "码头", "旅人在码头做事"),
                planned(15, "林岚", "likes", "春雨", "林岚喜欢春雨"),
                planned(16, "旅人", "likes", "桂花茶", "旅人最爱喝桂花茶"),
                planned(18, "林岚", "likes", "冬雪", "林岚不再喜欢春雨，已改为冬雪"),
                planned(19, "旅人", "prefers", "靠窗的位置", "旅人喜欢靠窗的位置"),
                planned(21, "林岚", "likes", "秋天", "林岚不再喜欢冬雪，已改为秋天"),
                planned(22, "旅人", "works_at", "书店", "旅人不再去码头了，现在在书店帮工"),
                planned(24, "林岚", "likes", "什么季节都不喜欢", "林岚不再喜欢秋天，现在什么季节都不喜欢"),
                planned(30, "旅人", "works_at", "书店", "旅人不再去码头了，现在在书店帮工"),
            )
        val noise =
            NOISE_TURNS.mapIndexed { index, turn ->
                planned(turn, "环境", "other", "景$index", NOISE_RAWS[index])
            }
        val lamps = LAMP_TURNS.map { turn -> planned(turn, "路人", "other", "路灯", "路灯还亮着") }
        return main + noise + lamps
    }

    private fun planned(
        turn: Int,
        subject: String,
        relation: String,
        objectText: String,
        raw: String,
    ): PlannedLongFact {
        val fact =
            LongFact(
                subject = subject,
                relation = relation,
                objectText = objectText,
                raw = raw,
                type = bucketOf(relation),
            )
        return PlannedLongFact(turn, fact)
    }

    private fun bucketOf(relation: String): String =
        when (relation) {
            "likes", "dislikes", "prefers" -> "preference"
            "owns", "keeps", "has_item" -> "belonging"
            "works_at" -> "work"
            else -> "other"
        }

    private fun buildBranch(): LongBranchScenario {
        val a =
            listOf(
                branchMessage(265, 120, MessageRole.USER, "我在路边捡到一把铜钥匙。"),
                branchMessage(266, 265, MessageRole.ASSISTANT, "你把铜钥匙收进了口袋。"),
                branchMessage(267, 266, MessageRole.USER, "我把它贴身收好，免得弄丢。"),
                branchMessage(268, 267, MessageRole.ASSISTANT, "嗯，雨夜里别弄丢了。"),
                branchMessage(269, 268, MessageRole.USER, "今晚先找个地方住下。"),
                branchMessage(270, 269, MessageRole.ASSISTANT, "前头有间亮着灯的铺子。"),
            )
        val regenerated =
            listOf(
                branchMessage(271, 120, MessageRole.USER, "我决定不捡路边的任何东西，直接回家。"),
                branchMessage(272, 271, MessageRole.ASSISTANT, "那你撑好伞，慢慢走。"),
            )
        return LongBranchScenario(
            parentId = 120,
            messages = a + regenerated,
            keyFact = LongFact("旅人", "has_item", "铜钥匙", "旅人在路边捡到一把铜钥匙", type = "belonging"),
            keySourceId = 269,
            query = "我身上有铜钥匙吗？",
            keyTerm = "铜钥匙",
            leafCommon = 120,
            leafA = 270,
            leafRegenerated = 272,
        )
    }

    private fun branchMessage(
        id: Long,
        parent: Long,
        role: MessageRole,
        content: String,
    ): MessageEntity =
        MessageEntity(
            id = id,
            conversationId = 1L,
            role = role.storageValue,
            content = content,
            createdAt = id,
            parentId = parent,
        )

    private const val REPLY_TO_FACT = "嗯，我记下了。"

    private val FILLER_USER =
        listOf(
            "窗外还在下雨，我把伞靠在门边。",
            "店里很安静，只听见炉火轻轻响。",
            "我翻了几页旧书，又把它合上。",
            "街上的灯一盏一盏亮起来了。",
            "茶已经凉了，我捧着杯子暖手。",
            "远处传来一阵钟声，很快又散了。",
            "我把围巾往上拉了拉，继续等你说话。",
            "雨点敲着屋檐，像有人慢慢数着节拍。",
            "书架最上层落了一层薄灰。",
            "我往窗外看了一眼，路上没有行人。",
        )

    private val FILLER_ASSISTANT =
        listOf(
            "嗯，我听着呢。",
            "外头的雨还没停。",
            "那就多坐一会儿吧。",
            "我把灯芯拨亮了一些。",
            "炉子上还温着茶。",
            "你慢慢说，不着急。",
            "玻璃上都是水汽。",
            "夜深了，街上更静了。",
        )
}
