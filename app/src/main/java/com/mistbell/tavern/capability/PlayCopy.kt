package com.mistbell.tavern.capability

/**
 * 玩法界面上的短句。
 *
 * 放在这里是为了不靠 Compose 也能核对：默认值和已经写下的 0 不是同一句话，
 * 待叙述的判定和更早的判定也不是同一句。布尔与枚举在 StateText 里按类型显示。
 * 玩家聊天不再提供开关。固定探路的说明留在开发验证里，不从角色卡或当前剧情取目标。
 */
object PlayCopy {
    const val SETTLED = "判定已结算。"

    /**
     * 难度和扣减跟内置检定走，不在这里另写死一份。
     * 玩家界面不展示这句。场景条件还没有可靠来源。
     */
    val PROBE: String =
        "难度 " + BuiltInPlay.DIFFICULTY +
            "。成功点亮暗记；失败体力减 " + BuiltInPlay.VIGOR_STEP +
            "。结果留到下一次回复再讲。"

    private const val SUMMARY_COUNT = 2
    private const val NEXT = "还没讲，下一次回复会补上这次结果。"
    private const val EARLIER = "这是更早的判定，不会再写进后面的回复。"
    private const val NONE = "（无）"

    fun summary(rows: List<PlayRow>): String {
        return rows
            .filter { !it.retired }
            .take(SUMMARY_COUNT)
            .joinToString(" · ") { row ->
                val word = if (row.settled) "当前" else "默认"
                row.label + " " + word + " " + StateText.shown(row.type, row.value)
            }
    }

    /**
     * 只列已经写下的状态。没改过的默认体力、钱不出现在故事里。
     * 未揭示的键在库里没有偏离默认值的行，因此也不会出现在摘要里。
     */
    fun settledSummary(rows: List<PlayRow>): String {
        return rows
            .filter { it.settled && !it.retired }
            .joinToString(" · ") { row -> row.label + " " + StateText.shown(row.type, row.value) }
    }

    fun status(row: PlayRow): String = current(row) + "。" + owner(row)

    fun hint(row: PlayRow): String {
        return when (row.path) {
            BuiltInPlay.VIGOR -> "探路失败扣 " + BuiltInPlay.VIGOR_STEP + "。这里不能手改。"
            BuiltInPlay.COIN -> "整数，0 到 " + BuiltInPlay.COIN_MAX + "。"
            BuiltInPlay.STANCE -> "只能选从容或紧绷。"
            BuiltInPlay.TAGS -> "可多选茶、灯。都不选就是空。"
            BuiltInPlay.MARK -> "探路成功才点亮。模型看不到。"
            else -> ""
        }
    }

    fun checkLine(check: StoredCheck): String {
        val life = if (check.pendingPrompt) NEXT else EARLIER
        return SkillCheck.prose(check) + life
    }

    fun wrote(
        path: String,
        value: String,
    ): String = "已记下" + BuiltInPlay.label(path) + "：" + shown(value)

    fun shown(value: String): String {
        val text =
            when {
                value.isEmpty() -> NONE
                value.contains(',') -> value.split(',').joinToString("、", transform = BuiltInPlay::choiceLabel)
                else -> BuiltInPlay.choiceLabel(value)
            }
        return text
    }

    private fun current(row: PlayRow): String {
        val head = if (row.settled) "当前 " else "默认 "
        val tail =
            when {
                !row.settled -> "，还没改过"
                atFloor(row) -> "，已经到下限"
                else -> ""
            }
        return head + StateText.shown(row.type, row.value) + tail
    }

    private fun owner(row: PlayRow): String {
        return when {
            row.hidden -> "只给你看"
            row.ruleOwned -> "规则改"
            else -> "你来写"
        }
    }

    private fun atFloor(row: PlayRow): Boolean {
        val min = row.min ?: return false
        return row.type == StateType.NUMBER && row.value == min.toString()
    }
}
