package com.mistbell.tavern.story

import com.mistbell.tavern.capability.scene.StoryBinding
import com.mistbell.tavern.capability.scene.StoryCatalog
import com.mistbell.tavern.capability.scene.StoryDefinition

/**
 * 内置故事目录。
 *
 * 内容分别放在各故事对象里，目录只负责列出与按绑定查找。
 * 绑定按 id、版本与摘要命中；对不上就返回空，按条件冲突处理，不拿别的版本硬套。
 */
object BuiltInStories : StoryCatalog {
    val entries: List<BuiltInStory> = listOf(RainyBookstoreStory.entry, ShiftCoverStory.entry)

    private val definitions: List<StoryDefinition> = entries.mapNotNull { it.definition }

    fun entry(key: String): BuiltInStory? = entries.firstOrNull { it.key == key }

    override fun find(binding: StoryBinding): StoryDefinition? =
        definitions.firstOrNull { story ->
            story.id == binding.storyId && story.version == binding.version && story.digest == binding.digest
        }
}
