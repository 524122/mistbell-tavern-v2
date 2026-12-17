package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.core.Digest

/**
 * 一个内置故事的定义：初始场景、状态键表与场景表。
 *
 * 规则只由宿主内置，不从角色卡的名称、标签、台词、玩家输入或模型输出推断。
 * 定义变了要升 version；绑定固定记录 id、version 与 digest，旧会话不会被新定义硬套。
 */
data class StoryDefinition(
    val id: String,
    val version: Int,
    val digest: String,
    val initialScene: String,
    val keys: List<StateKey>,
    val scenes: List<SceneDefinition>,
) {
    fun scene(sceneId: String): SceneDefinition? = scenes.firstOrNull { it.id == sceneId }

    fun binding(): StoryBinding = StoryBinding(id, version, digest)

    companion object {
        fun create(
            id: String,
            version: Int,
            initialScene: String,
            keys: List<StateKey>,
            scenes: List<SceneDefinition>,
        ): StoryDefinition {
            val digest = digestOf(id, version, initialScene, keys, scenes)
            return StoryDefinition(id, version, digest, initialScene, keys, scenes)
        }

        private fun digestOf(
            id: String,
            version: Int,
            initialScene: String,
            keys: List<StateKey>,
            scenes: List<SceneDefinition>,
        ): String {
            val text =
                buildString {
                    append(id).append('|').append(version).append('|').append(initialScene).append('|')
                    keys.forEach { key ->
                        append(key.path).append(',').append(key.type).append(',').append(key.defaultValue)
                        append(',').append(key.writer).append(',').append(key.visibility)
                        append(',').append(key.min).append(',').append(key.max)
                        append(',').append(key.members.joinToString(";")).append(',').append(key.label)
                        append('|')
                    }
                    scenes.forEach { scene -> append(scene.id).append(',').append(scene.label).append('|') }
                }
            return Digest.sha256(text)
        }
    }
}

/** 场景定义：玩家读到的名字与稳定 id。行动表在阶段 5 接入。 */
data class SceneDefinition(
    val id: String,
    val label: String,
)

/** 会话对故事的显式绑定。只有宿主发起的流程会写入，普通卡与旧会话没有。 */
data class StoryBinding(
    val storyId: String,
    val version: Int,
    val digest: String,
)

/** 故事定义的查找口。版本或摘要对不上返回空，调用方按条件冲突处理。 */
fun interface StoryCatalog {
    fun find(binding: StoryBinding): StoryDefinition?
}
