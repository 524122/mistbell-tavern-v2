package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow

/**
 * 聊天顶栏。角色名只占一行，放不下就省略。
 * 故事记录与幕后详情从「更多」进。玩家不用先找一个开关才能说话。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTopBar(
    state: ChatUiState,
    panels: OpenPanels,
    onBack: () -> Unit,
    onPanels: (OpenPanels) -> Unit,
) {
    TopAppBar(
        title = {
            Text(
                state.characterName.ifBlank { "对话" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
        actions = {
            ChatOverflow(panels, onPanels)
        },
    )
}

/**
 * 故事记录和幕后详情从这里进。点开一块时把另一块关上。
 */
@Composable
private fun ChatOverflow(
    panels: OpenPanels,
    onPanels: (OpenPanels) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val pick = { next: OpenPanels ->
        expanded = false
        onPanels(next)
    }
    Box {
        TextButton(onClick = { expanded = true }) { Text(ChatBarCopy.MORE) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(ChatBarCopy.journal(panels.journal)) },
                onClick = { pick(OpenPanels(journal = !panels.journal, behind = false)) },
            )
            DropdownMenuItem(
                text = { Text(ChatBarCopy.behind(panels.behind)) },
                onClick = { pick(OpenPanels(journal = false, behind = !panels.behind)) },
            )
        }
    }
}
