package com.mistbell.tavern.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

/** 消息区下面挂着的面板：故事记录、幕后详情、分支。 */
@Composable
internal fun ChatPanels(
    state: ChatUiState,
    viewModel: ChatViewModel,
    panels: ChatPanelsState,
    maxHeight: Dp,
) {
    if (panels.journal) StoryJournalPanel(state, viewModel::lock, maxHeight)
    if (panels.behind) BehindPanel(state, maxHeight)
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
