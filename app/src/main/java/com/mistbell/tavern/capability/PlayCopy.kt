package com.mistbell.tavern.capability

/**
 * 玩法界面上的短句。
 *
 * 放在这里是为了不靠 Compose 也能核对：默认值和已经写下的 0 不是同一句话，
 * 待叙述的判定和更早的判定也不是同一句。
 * 顶栏写点击后的动作。回复还在生成时按钮不可点，并改成 [TOGGLE_LATER]。
 * 这是内置的一次试验检定，不从角色卡或当前剧情取目标。
 */
object PlayCopy {
    const val OPEN_PLAY = "开启玩法"
    const val CLOSE_PLAY = "关闭玩法"
    const val TOGGLE_LATER = "回复结束后再切换"
    const val INTRO = "测试玩法。这些数值只有开着才会进入后面的回复。探路不跟角色卡或当前剧情挂钩。"
    const val SETTLED = "判定已结算。"

    /**
     * 顶栏写点击后的动作。回复生成中不可点，并改成 [TOGGLE_LATER]。
     * 本地结算同样不可点，但那时不是在等回复，文案仍是开启或关闭。
     */
    fun toggle(
        sending: Boolean,
        settling: Boolean,
        playEnabled: Boolean,
    ): Toggle {
        val label =
            if (sending) {
                TOGGLE_LATER
            } else if (playEnabled) {
                CLOSE_PLAY
            } else {
                OPEN_PLAY
            }
        return Toggle(label, enabled = !sending && !settling)
    }

    class Toggle(
        val label: String,
        val enabled: Boolean,
    )

    /**
     * 难度和扣减跟内置检定走，不在这里另写死一份。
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
                row.label + " " + word + " " + shown(row.value)
            }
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
        return head + shown(row.value) + tail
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
