package com.mistbell.tavern.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

/** 消息区下面挂着的面板：记得、注入溯源、分支。 */
@Composable
internal fun ChatPanels(
    state: ChatUiState,
    viewModel: ChatViewModel,
    panels: ChatPanelsState,
    maxHeight: Dp,
) {
    if (panels.memory) MemoryPanel(state.branchMemories(), viewModel::lock, maxHeight)
    if (panels.trace) TracePanel(state.trace, maxHeight)
    if (panels.branch) {
        BranchPanel(
            state = state,
            onSwitch = { id -> viewModel.branches.switchTo(id) },
            onRechoose = { id -> viewModel.branches.rechoose(id) },
            onRegenerate = { id -> viewModel.branches.regenerate(id) },
            maxHeight = maxHeight,
        )
    }
}

/** 分支入口。没有别的路、也不能重新生成时不占位置。 */
@Composable
internal fun BranchControls(
    state: ChatUiState,
    panels: ChatPanelsState,
) {
    BranchEntry(
        count = state.branchPoints.size,
        canRegenerate = state.canRegenerate,
        open = panels.branch,
        onToggle = panels::toggleBranch,
    )
}
