package com.mistbell.tavern.capability.scene

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.PlayRecord
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StateKey
import com.mistbell.tavern.capability.StoredCheck

enum class PlayEventKind {
    CELL,
    CHECK,
    NARRATED,
    SCENE,
}

/**
 * 玩法表里的一行，按锚点挂在消息树上。
 *
 * 锚点为空表示会话根：迁移上来的旧行都落在这里，对整条会话生效。
 * 新事件锚定在当时的活跃叶或行动消息上，只在经过它的路径上生效。
 */
data class PlayLogEvent(
    val id: Long,
    val kind: PlayEventKind,
    val anchorMessageId: Long? = null,
    val path: String = "",
    val value: String = "",
    val locked: Boolean = false,
    val retired: Boolean = false,
    val check: StoredCheck? = null,
)

/**
 * 场景解析结果。sceneId 为空时可能是没有绑定故事，也可能是条件冲突，由 conflict 区分。
 *
 * [keys] 是**完整目录**，不做过滤：玩家栏照着它显示已经结算的状态。
 * 提示词要哪几个键，由组装提示词的那一层自己挑。
 */
data class SceneState(
    val binding: StoryBinding? = null,
    val sceneId: String? = null,
    val sceneLabel: String? = null,
    val conflict: String? = null,
    val keys: List<StateKey> = BuiltInPlay.keys,
)

/**
 * 一次读取的结果：界面、提示词、行动解析与叙述确认看同一份折叠，不在各自那里重算。
 *
 * definition 只在绑定命中本机定义时给出；activeLeafId 与 revision 参与行动令牌的过期校验。
 */
data class PlaySnapshot(
    val scene: SceneState = SceneState(),
    val cells: List<StateCell> = emptyList(),
    val latestCheck: StoredCheck? = null,
    val pendingChecks: List<StoredCheck> = emptyList(),
    val definition: StoryDefinition? = null,
    val activeLeafId: Long? = null,
    val revision: Long = 0L,
    /**
     * 活跃路径上的玩法事实，按发生的顺序。
     *
     * 经历、状态变化与判定历史读的是这一份：只包含当前路径上的事实，
     * 换到另一条分支后，那条路径的行动与状态变化不会出现。
     */
    val records: List<PlayRecord> = emptyList(),
)

/** 折叠结果。仓库在外面套上绑定与键表，变成 [PlaySnapshot]。 */
data class FoldedPlay(
    val sceneId: String? = null,
    val sceneLabel: String? = null,
    val conflict: String? = null,
    val cells: List<StateCell> = emptyList(),
    val latestCheck: StoredCheck? = null,
    val pendingChecks: List<StoredCheck> = emptyList(),
    /** 活跃路径上实际应用了多少条事件；任一事件变化都会让它变化。 */
    val revision: Long = 0L,
)

/**
 * 把玩法事件沿活跃路径折叠成当前状态、场景与未叙述判定。
 *
 * 路径按根到活跃叶排列；锚定为空的事件属于根，先应用；同一节点内按事件 id 升序。
 * 不在活跃路径上的事件不参与，分支之间因此互不污染。
 */
object PlayFold {
    const val CONFLICT_INITIAL = "故事的初始场景不存在"
    const val CONFLICT_UNKNOWN = "场景转换到了未定义的场景"
    const val CONFLICT_CHAIN = "场景转换的起点接不上"
    const val CONFLICT_SCENE = "当前场景不在故事定义里"
    const val CONFLICT_PATH = "当前路径无法确定"

    /**
     * 路径损坏时不从初始场景开工，也不吃挂在消息上的事件。
     * 根上的状态和判定记录留着，但确认可能写在看不见的消息上，所以先不自动再讲。
     * 路径恢复后按原事件重算，不改库存里的判定。
     */
    fun foldRootOnly(events: List<PlayLogEvent>): FoldedPlay {
        val roots = events.filter { it.anchorMessageId == null && it.kind != PlayEventKind.SCENE }
        val state = FoldState(null)
        roots.forEach(state::apply)
        val folded = state.resolve(roots.size.toLong())
        val latest = folded.latestCheck?.copy(pendingPrompt = false)
        return folded.copy(
            sceneId = null,
            sceneLabel = null,
            conflict = CONFLICT_PATH,
            latestCheck = latest,
            pendingChecks = emptyList(),
        )
    }

    fun fold(
        definition: StoryDefinition?,
        events: List<PlayLogEvent>,
        activePath: List<Long>,
    ): FoldedPlay {
        val state = FoldState(definition)
        val ordered = ordered(events, activePath)
        ordered.forEach(state::apply)
        return state.resolve(ordered.size.toLong())
    }

    private fun ordered(
        events: List<PlayLogEvent>,
        activePath: List<Long>,
    ): List<PlayLogEvent> {
        val positions = activePath.withIndex().associate { (index, id) -> id to index + 1 }
        return events
            .mapNotNull { event ->
                val anchor = event.anchorMessageId
                val order = if (anchor == null) ROOT_ORDER else positions[anchor] ?: return@mapNotNull null
                Positioned(order, event.id, event)
            }.sortedWith(compareBy<Positioned> { it.order }.thenBy { it.id })
            .map { it.event }
    }

    private const val ROOT_ORDER = 0

    private data class Positioned(
        val order: Int,
        val id: Long,
        val event: PlayLogEvent,
    )
}

private class FoldState(
    private val definition: StoryDefinition?,
) {
    private val cells = LinkedHashMap<String, StateCell>()
    private val checks = mutableListOf<StoredCheck>()
    private val seenChecks = mutableSetOf<Long>()
    private val acknowledged = mutableSetOf<Long>()
    private var scene: String? = definition?.initialScene
    private var conflict: String? = initialConflict()

    fun apply(event: PlayLogEvent) {
        when (event.kind) {
            PlayEventKind.CELL -> cells[event.path] = StateCell(event.path, event.value, event.locked, event.retired)
            PlayEventKind.CHECK ->
                event.check?.let { check ->
                    checks += check
                    seenChecks += check.id
                }
            PlayEventKind.NARRATED -> acknowledge(event.path)
            PlayEventKind.SCENE -> advance(event)
        }
    }

    fun resolve(revision: Long): FoldedPlay {
        if (definition != null && conflict == null && definition.scene(scene.orEmpty()) == null) {
            conflict = PlayFold.CONFLICT_SCENE
        }
        val label = if (definition != null && conflict == null) scene?.let { definition.scene(it)?.label } else null
        val pendingIds = checks.filter { it.pendingPrompt && it.id !in acknowledged }.map { it.id }.toSet()
        val latest = checks.lastOrNull()?.let { it.copy(pendingPrompt = it.id in pendingIds) }
        val pending = checks.filter { it.id in pendingIds }.map { it.copy(pendingPrompt = true) }
        val sceneId = if (label != null) scene else null
        return FoldedPlay(sceneId, label, conflict, cells.values.toList(), latest, pending, revision)
    }

    private fun initialConflict(): String? {
        if (definition == null) return null
        return if (definition.scene(definition.initialScene) == null) PlayFold.CONFLICT_INITIAL else null
    }

    private fun acknowledge(path: String) {
        val checkId = path.toLongOrNull() ?: return
        if (checkId in seenChecks) acknowledged += checkId
    }

    private fun advance(event: PlayLogEvent) {
        if (definition == null || conflict != null) return
        when {
            event.path != scene -> conflict = PlayFold.CONFLICT_CHAIN
            definition.scene(event.value) == null -> conflict = PlayFold.CONFLICT_UNKNOWN
            else -> scene = event.value
        }
    }
}
