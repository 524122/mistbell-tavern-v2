package com.mistbell.tavern.story

import com.mistbell.tavern.data.interop.CharacterCard

/**
 * 纯聊天对照故事《代班看店》。
 *
 * 没有场景、状态键、检定或规则行动：玩家自由约定代班日期，宿主只负责普通对话与记忆。
 * 它用来对照《雨夜书店》：哪些体验换一份作品内容就能得到，哪些必须由宿主规则或控件支持。
 */
object ShiftCoverStory {
    const val KEY = "shift_cover"
    const val TITLE = "代班看店"
    const val BLURB = "书店这周要进一批旧书，林岚想请人代看半天店，时间由你来定。"

    val card: CharacterCard =
        CharacterCard(
            name = "林岚",
            description = "雾港旧书店的店主。她白天整理旧书、记账很仔细，也把答应过的事看得很重。",
            personality = "温和务实，记性很好；不喜欢空口的承诺。",
            scenario = "书店这周要进一批旧书，林岚一个人搬不完，想请人代看半天店，具体哪天由你来定。",
            firstMessage = "「这周店里要进一批旧书，我一个人搬不完。你这几天哪天有空，来替我看半天店？」",
            exampleMessage = "{{user}}：周五下午我有空。\n{{char}}：那就说定了，周五下午。我会记在账本上。",
            tags = listOf(TITLE, "日常"),
        )

    val entry: BuiltInStory =
        BuiltInStory(key = KEY, title = TITLE, blurb = BLURB, card = card, definition = null)
}
