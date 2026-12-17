package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateVisibility
import com.mistbell.tavern.capability.StateWriter

/**
 * 宿主内置的故事定义。
 *
 * 第一份是原创示范故事《雨夜书店》：阶段 4 验证场景与路径恢复，阶段 5 接入规则行动，
 * 数值与完整情节在阶段 6 随故事定稿。规则只在这里，卡与扩展都不能声明。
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
    const val VIGOR_COST = 5L
    const val CHECK_DIFFICULTY = 12

    const val ACTION_LOOK_LEDGER = "bookstore.look_ledger"
    const val ACTION_ENTER_FOREST = "bookstore.enter_forest"
    const val ACTION_READ_TRACKS = "forest.read_tracks"
    const val ACTION_FOLLOW_TRACKS = "forest.follow_tracks"
    const val ACTION_FOLLOW_STREAM = "forest.follow_stream"
    const val ACTION_RETURN_BOOKSTORE = "forest.return_bookstore"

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
                        visibility = StateVisibility.MODEL,
                        label = "钟声线索",
                        hiddenUntilRevealed = true,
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
                    SceneDefinition(
                        id = SCENE_BOOKSTORE,
                        label = "雨夜书店",
                        actions =
                            listOf(
                                SceneAction(
                                    id = ACTION_LOOK_LEDGER,
                                    label = "翻看旧账本",
                                    needs =
                                        listOf(
                                            StateCondition(KEY_CLUE_BELL, ConditionOp.EQUALS, "false"),
                                        ),
                                    success =
                                        ActionOutcome(
                                            writes = listOf(StateEffect.Set(KEY_CLUE_BELL, "true")),
                                            reveals = listOf(KEY_CLUE_BELL),
                                        ),
                                ),
                                SceneAction(
                                    id = ACTION_ENTER_FOREST,
                                    label = "进入森林",
                                    success = ActionOutcome(transition = SCENE_FOREST),
                                ),
                            ),
                    ),
                    SceneDefinition(
                        id = SCENE_FOREST,
                        label = "森林岔路",
                        actions =
                            listOf(
                                SceneAction(
                                    id = ACTION_READ_TRACKS,
                                    label = "辨认足迹",
                                    risk = "感知检定，失败消耗 5 点体力",
                                    check = CheckSpec(attribute = KEY_VIGOR, difficulty = CHECK_DIFFICULTY),
                                    success =
                                        ActionOutcome(
                                            reveals = listOf(KEY_TRACKS_VISIBLE),
                                        ),
                                    failure =
                                        ActionOutcome(
                                            writes =
                                                listOf(
                                                    StateEffect.Add(KEY_VIGOR, -VIGOR_COST),
                                                    StateEffect.Set(KEY_TRACKS_VISIBLE, "false"),
                                                ),
                                        ),
                                ),
                                SceneAction(
                                    id = ACTION_FOLLOW_TRACKS,
                                    label = "循着足迹走去",
                                    needs =
                                        listOf(
                                            StateCondition(KEY_TRACKS_VISIBLE, ConditionOp.EQUALS, "true"),
                                        ),
                                    success = ActionOutcome(),
                                ),
                                SceneAction(
                                    id = ACTION_FOLLOW_STREAM,
                                    label = "沿溪流走",
                                    success = ActionOutcome(),
                                ),
                                SceneAction(
                                    id = ACTION_RETURN_BOOKSTORE,
                                    label = "返回书店",
                                    success = ActionOutcome(transition = SCENE_BOOKSTORE),
                                ),
                            ),
                    ),
                ),
        )

    private val all = listOf(rainyBookstore)

    override fun find(binding: StoryBinding): StoryDefinition? {
        return all.firstOrNull { story ->
            story.id == binding.storyId && story.version == binding.version && story.digest == binding.digest
        }
    }
}
