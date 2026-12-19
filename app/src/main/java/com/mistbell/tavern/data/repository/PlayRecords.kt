package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateBook
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.FoldedPlay
import com.mistbell.tavern.capability.scene.PlayEventKind
import com.mistbell.tavern.capability.scene.PlayLogEvent
import com.mistbell.tavern.capability.scene.SceneState
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StoryBinding
import com.mistbell.tavern.capability.scene.StoryDefinition
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite

internal const val KIND_CELL = "cell"
internal const val KIND_CHECK = "check"
internal const val KIND_ACK = "ack"
internal const val KIND_SCENE = "scene"
private const val RULE_WRITER = "RULE"
private const val DEFAULT_REASON = "场景转换"
private const val NO_STORY = "没有绑定故事"
private const val STORY_UNAVAILABLE = "故事版本不可用"
private const val SCENE_CONFLICT = "场景条件冲突"
private const val UNKNOWN_SCENE = "没有这个场景"
private const val STALE_SCENE = "场景起点对不上"
private const val SAME_SCENE = "已经是这个场景"
private const val STALE_ANCHOR = "锚点不是当前活跃叶"

/** 场景转换的裁决结果：能转就给出起点与锚点，不能转就给出拒绝原因。 */
internal sealed class TransitionPlan {
    data class Move(
        val fromScene: String,
        val anchorMessageId: Long?,
    ) : TransitionPlan()

    data class Blocked(
        val reason: String,
    ) : TransitionPlan()
}

/** 旧行锚点为空，表示会话根；新行锚定在消息节点上。行动记录不参与折叠。 */
internal fun PlayEntryEntity.toPlayEvent(): PlayLogEvent? {
    return when (kind) {
        KIND_CELL -> PlayLogEvent(id, PlayEventKind.CELL, anchorMessageId, path, valueText, locked, retired)
        KIND_CHECK ->
            PlayLogEvent(
                id = id,
                kind = PlayEventKind.CHECK,
                anchorMessageId = anchorMessageId,
                check =
                    StoredCheck(
                        roll = roll,
                        difficulty = difficulty,
                        modifier = modifier,
                        success = success,
                        changes = valueText,
                        id = id,
                        pendingPrompt = pendingPrompt,
                        name = reason.ifBlank { BuiltInPlay.CHECK_NAME },
                    ),
            )
        KIND_ACK -> PlayLogEvent(id, PlayEventKind.NARRATED, anchorMessageId, path = path)
        KIND_SCENE -> PlayLogEvent(id, PlayEventKind.SCENE, anchorMessageId, path = path, value = valueText)
        else -> null
    }
}

internal fun CellWrite.toPlayEntry(anchor: Long?): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = KIND_CELL,
        path = cell.path,
        valueText = cell.value,
        writer = writer,
        reason = reason,
        turnId = turnId,
        locked = cell.locked,
        retired = cell.retired,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = updatedAt,
        pendingPrompt = false,
        anchorMessageId = anchor,
    )
}

internal fun CheckWrite.toPlayEntry(anchor: Long?): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = KIND_CHECK,
        path = "",
        valueText = check.changes,
        writer = "",
        reason = check.name,
        turnId = turnId,
        locked = false,
        retired = false,
        roll = check.roll,
        difficulty = check.difficulty,
        modifier = check.modifier,
        success = check.success,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = createdAt,
        pendingPrompt = true,
        anchorMessageId = anchor,
    )
}

internal fun ackEntry(
    conversationId: Long,
    checkId: Long,
    assistantMessageId: Long,
    now: Long,
): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = KIND_ACK,
        path = checkId.toString(),
        valueText = "",
        writer = "",
        reason = "",
        turnId = assistantMessageId,
        locked = false,
        retired = false,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = now,
        pendingPrompt = false,
        anchorMessageId = assistantMessageId,
    )
}

internal fun transitionEntry(
    write: SceneTransitionWrite,
    from: String,
    anchor: Long?,
): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = write.conversationId,
        kind = KIND_SCENE,
        path = from,
        valueText = write.toScene,
        writer = RULE_WRITER,
        reason = write.actionId ?: DEFAULT_REASON,
        turnId = write.now,
        locked = false,
        retired = false,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = write.now,
        pendingPrompt = false,
        anchorMessageId = anchor,
    )
}

internal fun StoryBindingEntity.toBinding(): StoryBinding = StoryBinding(storyId, storyVersion, storyDigest)

/**
 * 当前场景与键表。
 *
 * 键表给的是**完整目录**，这里不做过滤：玩家栏照着目录显示已经结算的状态，
 * 包括只给玩家看的键。场景对不上或故事版本不可用时，提示词那一层再按
 * 「已经写过、又能确认公开」过滤（见 [playPromptOf]）。
 *
 * 早先在这里就把键表过滤了，玩家栏跟着一起丢状态：
 * 场景链一冲突，已经写下的足迹就从栏上消失，而格子还在折叠结果里。
 */
internal fun sceneOf(
    stored: StoryBinding?,
    definition: StoryDefinition?,
    folded: FoldedPlay,
): SceneState {
    return when {
        stored == null -> SceneState()
        definition == null ->
            SceneState(
                binding = stored,
                conflict = STORY_UNAVAILABLE,
                keys = BuiltInPlay.keys,
            )
        folded.conflict != null ->
            SceneState(
                binding = stored,
                conflict = folded.conflict,
                keys = definition.keys,
            )
        else -> SceneState(stored, folded.sceneId, folded.sceneLabel, null, definition.keys)
    }
}

internal fun planTransition(
    write: SceneTransitionWrite,
    stored: StoryBinding?,
    definition: StoryDefinition?,
    folded: FoldedPlay?,
    path: List<Long>,
): TransitionPlan {
    val from = folded?.sceneId
    val reason = transitionRejection(write, stored, definition, folded, path)
    return if (reason == null && from != null) {
        TransitionPlan.Move(from, write.anchorMessageId)
    } else {
        TransitionPlan.Blocked(reason ?: SCENE_CONFLICT)
    }
}

private fun transitionRejection(
    write: SceneTransitionWrite,
    stored: StoryBinding?,
    definition: StoryDefinition?,
    folded: FoldedPlay?,
    path: List<Long>,
): String? {
    val from = folded?.sceneId
    return when {
        stored == null -> NO_STORY
        definition == null || folded == null -> STORY_UNAVAILABLE
        folded.conflict != null || from == null -> SCENE_CONFLICT
        else -> moveRejection(write, definition, from, path)
    }
}

private fun moveRejection(
    write: SceneTransitionWrite,
    definition: StoryDefinition,
    from: String,
    path: List<Long>,
): String? {
    return when {
        definition.scene(write.toScene) == null -> UNKNOWN_SCENE
        write.expectedFrom != null && write.expectedFrom != from -> STALE_SCENE
        from == write.toScene -> SAME_SCENE
        // 显式锚点必须是路径末端，也就是当前活跃叶。更早的消息是历史祖先，接在那里会改写已经走过的场景链。
        write.anchorMessageId != null && write.anchorMessageId != path.lastOrNull() -> STALE_ANCHOR
        else -> null
    }
}
