package com.mistbell.tavern.capability

import com.mistbell.tavern.capability.scene.PlaySnapshot

/**
 * 这一轮要不要把玩法状态和判定写进提示词。
 *
 * [checks] 只放还没叙述过的那些，按路径顺序排列；界面上的上次结果另查，不从这里读。
 * [include] 为假时，即使格子或判定还在，贡献者也什么都不交。
 * 缺省时，格子和判定都空着就不交，开着玩法但还没写过格子时由调用方显式打开。
 * [keys] 是本轮状态段用的键表：故事会话传自己的定义，旧会话默认内置表。
 * [scene] 是当前场景的公开名字；场景不确定或冲突时为空，不猜也不补。
 */
data class PlayPrompt(
    val cells: List<StateCell> = emptyList(),
    val checks: List<StoredCheck> = emptyList(),
    val include: Boolean = cells.isNotEmpty() || checks.isNotEmpty(),
    /** 为假时不交状态格。关掉玩法后只补讲已经落下的判定时用，避免空格子被写成默认体力。 */
    val includeState: Boolean = true,
    val keys: List<StateKey> = BuiltInPlay.keys,
    val scene: String? = null,
)

/**
 * 一次已经结算的判定。正文由规则生成，不从模型回复里抄。
 *
 * [id] 为 0 表示还没落库。[pendingPrompt] 为真时，下一轮成功落库前可以注入一次。
 * [name] 是结果句开头的行动名；旧演示的判定用内置固定名，故事行动用行动文案。
 */
data class StoredCheck(
    val roll: Int,
    val difficulty: Int,
    val modifier: Int,
    val success: Boolean,
    val changes: String,
    val id: Long = 0,
    val pendingPrompt: Boolean = false,
    val name: String = BuiltInPlay.CHECK_NAME,
)

/**
 * 由一次路径折叠结果决定这一轮提示词带什么。
 *
 * 绑定故事且场景可判定：带场景名、故事定义的键与全部未叙述判定，旧开关关着也带。
 * 绑定存在但场景冲突或版本不可用：不猜场景。键表只含已保存且能确认公开的格子，不补默认属性。待叙述判定照常交出。
 * 场景自己的键表始终是完整目录（见 [SceneState.keys]），过滤只在这一层做：
 * 玩家栏要照着完整目录显示已经结算的状态，不能跟着提示词一起丢。
 * 旧会话玩法开着：按旧语义注入内置状态表；只挂着判定时只讲判定，不补默认状态。
 */
fun playPromptOf(
    snapshot: PlaySnapshot,
    enabled: Boolean,
): PlayPrompt {
    val scene = snapshot.scene
    val pending = snapshot.pendingChecks
    return when {
        scene.binding != null && scene.sceneLabel != null ->
            PlayPrompt(
                cells = snapshot.cells,
                checks = pending,
                include = true,
                keys = scene.keys,
                scene = scene.sceneLabel,
            )
        scene.binding != null ->
            if (snapshot.cells.isEmpty() && pending.isEmpty()) {
                PlayPrompt()
            } else {
                PlayPrompt(
                    cells = snapshot.cells,
                    checks = pending,
                    include = true,
                    includeState = snapshot.cells.isNotEmpty(),
                    // 场景对不上：不猜状态。只交已经写过、又能确认公开的格子，
                    // 不补默认值，也不把只给玩家看的键交出去。
                    keys = confirmablePublicKeys(snapshot.cells, scene.keys),
                )
            }
        enabled ->
            PlayPrompt(
                cells = snapshot.cells,
                checks = pending,
                include = true,
                keys = scene.keys,
            )
        pending.isNotEmpty() -> PlayPrompt(checks = pending, include = true, includeState = false, keys = scene.keys)
        else -> PlayPrompt()
    }
}

/**
 * 场景对不上或故事定义不可用时，只留下目录里能确认对模型公开、而且已经写过的键。
 *
 * 认不出的路径、只给玩家看的键、还没写过的键，都留在本地，不进提示词，也不用默认值顶上。
 * [catalog] 默认是内置表；故事定义还在时传入它自己的键表，仍然不补没写过的默认值。
 */
fun confirmablePublicKeys(
    cells: List<StateCell>,
    catalog: List<StateKey> = BuiltInPlay.keys,
): List<StateKey> {
    val saved = cells.filter { !it.retired }.associateBy { it.path }
    return catalog.filter { key ->
        val cell = saved[key.path]
        cell != null &&
            key.visibility == StateVisibility.MODEL &&
            (!key.hiddenUntilRevealed || cell.value != key.defaultValue)
    }
}
