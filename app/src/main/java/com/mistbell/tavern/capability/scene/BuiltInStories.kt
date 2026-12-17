package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateVisibility
import com.mistbell.tavern.capability.StateWriter

/**
 * 宿主内置的故事定义。
 *
 * 第一份是原创示范故事《雨夜书店》，阶段 4 只用它验证初始场景、转换与路径恢复；
 * 数值与行动在阶段 6 随故事定稿。
 */
object BuiltInStories : StoryCatalog {
    const val RAINY_BOOKSTORE_ID = "builtin.rainy-bookstore"
    const val RAINY_BOOKSTORE_VERSION = 1
    const val SCENE_BOOKSTORE = "bookstore"
    const val SCENE_FOREST = "forest"
    const val KEY_VIGOR = "vigor"
    const val KEY_CLUE_BELL = "clue_bell"
    const val KEY_TRACKS_VISIBLE = "tracks_visible"
    const val VIGOR_DEFAULT = "80"
    const val VIGOR_MAX = 100L

    val rainyBookstore: StoryDefinition =
        StoryDefinition.create(
            id = RAINY_BOOKSTORE_ID,
            version = RAINY_BOOKSTORE_VERSION,
            initialScene = SCENE_BOOKSTORE,
            keys =
                listOf(
                    StateKey(
                        path = KEY_VIGOR,
                        type = StateType.NUMBER,
                        defaultValue = VIGOR_DEFAULT,
                        writer = StateWriter.RULE,
                        visibility = StateVisibility.MODEL,
                        min = 0,
                        max = VIGOR_MAX,
                        label = "体力",
                    ),
                    StateKey(
                        path = KEY_CLUE_BELL,
                        type = StateType.BOOLEAN,
                        defaultValue = "false",
                        writer = StateWriter.RULE,
                        visibility = StateVisibility.PLAYER,
                        label = "钟声线索",
                    ),
                    StateKey(
                        path = KEY_TRACKS_VISIBLE,
                        type = StateType.BOOLEAN,
                        defaultValue = "true",
                        writer = StateWriter.RULE,
                        visibility = StateVisibility.PLAYER,
                        label = "足迹",
                    ),
                ),
            scenes =
                listOf(
                    SceneDefinition(SCENE_BOOKSTORE, "雨夜书店"),
                    SceneDefinition(SCENE_FOREST, "森林岔路"),
                ),
        )

    private val all = listOf(rainyBookstore)

    override fun find(binding: StoryBinding): StoryDefinition? {
        return all.firstOrNull { story ->
            story.id == binding.storyId && story.version == binding.version && story.digest == binding.digest
        }
    }
}
