package com.mistbell.tavern.story

import com.mistbell.tavern.capability.scene.StoryDefinition
import com.mistbell.tavern.data.interop.CharacterCard

/**
 * 宿主内置的一部故事：玩家看到的名字、简介与人物卡，以及可选的规则定义。
 *
 * 规则定义为空时就是纯聊天故事：没有场景、状态或规则行动，只靠对话与记忆。
 * 内容放在 story 包里，不混进通用聊天、记忆、网络或场景引擎。
 */
data class BuiltInStory(
    val key: String,
    val title: String,
    val blurb: String,
    val card: CharacterCard,
    val definition: StoryDefinition? = null,
) {
    val hasRules: Boolean get() = definition != null
}
