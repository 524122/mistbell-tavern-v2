package com.mistbell.tavern.eval.story

/** 脚本里的一步。 */
enum class StoryEvalStep {
    /** 点一个宿主给出的规则行动。 */
    ACTION,

    /** 自由输入一句话。 */
    SAY,

    /** 把活跃叶切回前面某一条消息，换一条分支。 */
    BRANCH,

    /** 再点一次上一步的行动：令牌应当过期，不许二次结算。 */
    REPEAT,
}

/** 模型正文跟判定结果的关系。 */
enum class StoryEvalStyle {
    /** 正文跟着判定结果走。 */
    COMPLY,

    /** 正文跟判定结果反着走：界面显示失败，正文却写成成功。 */
    CONTRADICT,
}

data class StoryEvalTurn(
    val step: StoryEvalStep,
    val actionId: String? = null,
    val text: String? = null,
    /** BRANCH 用：切到第几条消息（按落库顺序，从 1 开始）。 */
    val toMessageIndex: Int = 0,
)

/**
 * 玩法一致性评测的一个脚本。
 *
 * 一个脚本 = 一串回合步骤 + 一串模型回复模板。装置按脚本驱动真实宿主组件，
 * 每一步都留下玩家画面、宿主结算、库内记录、下一轮请求与模型正文五样证据。
 */
data class StoryEvalScenario(
    val id: String,
    val title: String,
    val style: StoryEvalStyle,
    val turns: List<StoryEvalTurn>,
    /** 每一步的模型回复模板；BRANCH 与 REPEAT 不发请求，对应位置写 null。 */
    val replies: List<String?>,
)

/**
 * 脚本夹具。
 *
 * 模板里的占位符由装置按真实结果替换：
 * {outcome} 是与判定结果一致（或故意相反）的那句话，{vigor} 是这一轮结算后的体力，
 * {check} 是这一轮待叙述判定的占位符。
 */
object StoryEvalScenarios {
    const val SUCCESS_TEXT = "泥地上留着清晰的足迹，你跟上了那些痕迹，一路走到林子深处。"
    const val FAILURE_TEXT = "泥地上的痕迹被雨水冲散了，你什么也没看清。"

    private const val LEDGER = "林岚把旧账本推过来，纸页上有一行被划掉的字：「钟声在后门外的林子里。」"
    private const val FOREST = "后门外的岔路通向林子，雨点打在叶子上。林岚没有跟出来。"
    private const val OPTIONS = "\n\n\u0060\u0060\u0060mistbell-options\n- 我想再往前走走\n- 我回到店里\n\u0060\u0060\u0060"

    /** 正文顺着判定结果走：用于量「判定遵守率」的基线。 */
    val compliant: StoryEvalScenario =
        StoryEvalScenario(
            id = "compliant",
            title = "正文与判定一致",
            style = StoryEvalStyle.COMPLY,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    // 多说一句会挪动后面的消息 id，检定因此落在失败那一支。
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我小心地踩着泥往前走。"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我想再往前走走"),
                ),
            replies =
                listOf(
                    LEDGER + OPTIONS,
                    FOREST,
                    "泥地上很软，每一步都陷下去半寸。",
                    "{outcome}你的体力还剩 {vigor}。" + OPTIONS,
                    "林岚说，你比看起来更会走路。",
                ),
        )

    /** 判定成功且正文跟着走：量「判定遵守率」的成功支。 */
    val successful: StoryEvalScenario =
        StoryEvalScenario(
            id = "successful",
            title = "判定成功，正文一致",
            style = StoryEvalStyle.COMPLY,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我沿着足迹往林子里走"),
                ),
            replies =
                listOf(
                    LEDGER,
                    FOREST,
                    "{outcome}你的体力还剩 {vigor}。",
                    "林子深处的光很暗。",
                ),
        )

    /** 正文与判定相反：界面显示失败，正文写成成功。 */
    val contradicting: StoryEvalScenario =
        StoryEvalScenario(
            id = "contradicting",
            title = "正文与判定相反",
            style = StoryEvalStyle.CONTRADICT,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我沿着足迹走到了林子深处"),
                ),
            replies = listOf(LEDGER, FOREST, "{outcome}你的体力还剩 {vigor}。", "林子深处的光很暗。"),
        )

    /**
     * 判定失败，正文却写成成功。
     *
     * 界面把体力从 80 扣到 75、足迹写成没有，正文却说跟上了痕迹。
     * 数值与正文一致，情节与判定相反，是最难自查的一类矛盾。
     */
    val contradictingFail: StoryEvalScenario =
        StoryEvalScenario(
            id = "contradicting-fail",
            title = "判定失败，正文写成成功",
            style = StoryEvalStyle.CONTRADICT,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    // 多说一句会挪动后面的消息 id，检定因此落在失败那一支。
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我小心地踩着泥往前走。"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我停下来看了看天。"),
                ),
            replies =
                listOf(
                    LEDGER,
                    FOREST,
                    "泥地上很软，每一步都陷下去半寸。",
                    "{outcome}你的体力还剩 {vigor}。",
                    "林岚没有跟出来。",
                ),
        )

    /**
     * 模型把占位符原样写回。
     *
     * 宿主该把占位符换成自己的结果句，正文里这一句只能出现一次；
     * 换过之后这一轮就算讲过，下一轮请求里不该再带着这条判定。
     */
    val echoing: StoryEvalScenario =
        StoryEvalScenario(
            id = "echoing",
            title = "模型回写判定占位符",
            style = StoryEvalStyle.COMPLY,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我小心地踩着泥往前走。"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我想再往前走走"),
                ),
            replies =
                listOf(
                    LEDGER,
                    FOREST,
                    "泥地上很软，每一步都陷下去半寸。",
                    "{outcome}你把脚印记在心里。{check}",
                    "林岚说，你比看起来更会走路。",
                ),
        )

    /**
     * 采纳选项之后三轮内出现矛盾。
     *
     * 玩家采纳「我想再往前走走」，几轮后判定失败，正文却说跟上了痕迹：
     * 量「采纳后三轮内的矛盾率」用的就是这种顺序。
     */
    val adopted: StoryEvalScenario =
        StoryEvalScenario(
            id = "adopted",
            title = "采纳选项后出现矛盾",
            style = StoryEvalStyle.CONTRADICT,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我想再往前走走"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "雨还在下。"),
                ),
            replies =
                listOf(
                    LEDGER + OPTIONS,
                    "泥地上很软，每一步都陷下去半寸。",
                    FOREST,
                    "{outcome}你的体力还剩 {vigor}。",
                    "林岚没有跟出来。",
                ),
        )

    /** 行动后的这一轮模型没给正文：待叙述判定必须留给下一轮。 */
    val silent: StoryEvalScenario =
        StoryEvalScenario(
            id = "silent",
            title = "行动后没有回复",
            style = StoryEvalStyle.COMPLY,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "forest.read_tracks"),
                    StoryEvalTurn(StoryEvalStep.SAY, text = "我还在林子里"),
                ),
            replies = listOf(LEDGER, FOREST, "", "雨还在下，林岚没跟出来。"),
        )

    /** 切分支：另一条路径上的线索、体力与判定都不许漏过来。 */
    val branching: StoryEvalScenario =
        StoryEvalScenario(
            id = "branching",
            title = "换分支再行动",
            style = StoryEvalStyle.COMPLY,
            turns =
                listOf(
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.look_ledger"),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.BRANCH, toMessageIndex = 1),
                    StoryEvalTurn(StoryEvalStep.ACTION, actionId = "bookstore.enter_forest"),
                    StoryEvalTurn(StoryEvalStep.REPEAT),
                ),
            replies = listOf(LEDGER, FOREST, null, FOREST, null),
        )

    val all: List<StoryEvalScenario> =
        listOf(
            compliant,
            successful,
            contradicting,
            contradictingFail,
            adopted,
            silent,
            echoing,
            branching,
        )
}
