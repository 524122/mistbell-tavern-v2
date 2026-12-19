package com.mistbell.tavern.story

import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StateType
import com.mistbell.tavern.capability.StateVisibility
import com.mistbell.tavern.capability.StateWriter
import com.mistbell.tavern.capability.scene.ActionOutcome
import com.mistbell.tavern.capability.scene.CheckSpec
import com.mistbell.tavern.capability.scene.ConditionOp
import com.mistbell.tavern.capability.scene.SceneAction
import com.mistbell.tavern.capability.scene.SceneDefinition
import com.mistbell.tavern.capability.scene.StateCondition
import com.mistbell.tavern.capability.scene.StateEffect
import com.mistbell.tavern.capability.scene.StoryDefinition
import com.mistbell.tavern.data.interop.CharacterCard

/**
 * 原创示范故事《雨夜书店》的内容与规则定义。
 *
 * 这里只放这一部作品自己的文案、人物卡、场景与行动；通用结算、提示词、记忆和网络都在各自包里。
 * 改效果语义要升 VERSION；只改人物卡文案不会改变故事摘要。
 * 旧版本会话仍按绑定的版本与摘要解释，宿主不静默改写。
 */
object RainyBookstoreStory {
    const val KEY = "rainy_bookstore"
    const val TITLE = "雨夜书店"
    const val BLURB = "雨夜里的旧书店。林岚问你要买书，还是躲雨；柜台上摊着旧账本，后门外是森林。"
    const val ID = "builtin.rainy-bookstore"
    const val VERSION = 1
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

    val card: CharacterCard =
        CharacterCard(
            name = "林岚",
            description =
                "雾港旧书店的店主。她总在傍晚点起柜台后的灯，把旧账本摊在手边，记账时一丝不苟。" +
                    "有人说书店后门的岔路通向林子，雨夜能听见远处的钟声。",
            personality = "温和却话少，对书和账本很认真；不喜欢把话说满，也不替别人做决定。",
            scenario = "雨夜，旧书店还没打烊。柜台上摊着旧账本，后门外是通往森林的岔路。",
            firstMessage = "「要买书，还是躲雨？」",
            exampleMessage = "{{user}}：我来躲雨。\n{{char}}：……那先把伞收起来吧。柜台上有本旧账本，想看就看。",
            tags = listOf(TITLE, "场景行动"),
        )

    val definition: StoryDefinition =
        StoryDefinition.create(
            id = ID,
            version = VERSION,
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

    val entry: BuiltInStory =
        BuiltInStory(key = KEY, title = TITLE, blurb = BLURB, card = card, definition = definition)
}
