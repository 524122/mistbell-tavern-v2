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
import com.mistbell.tavern.capability.PlayCopy

/**
 * 聊天顶栏。角色名只占一行，放不下就省略。
 * 玩法开关留在外面。记得和注入溯源从「更多」进，不再和名字抢宽度。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTopBar(
    state: ChatUiState,
    panels: OpenPanels,
    onBack: () -> Unit,
    onTogglePlay: (Boolean) -> Unit,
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
            PlayToggle(state, onTogglePlay)
            ChatOverflow(state.memories.size, panels, onPanels)
        },
    )
}

/**
 * 文案是点击后的动作。回复生成或结算时不可点，避免点了没有任何反馈。
 */
@Composable
private fun PlayToggle(
    state: ChatUiState,
    onToggle: (Boolean) -> Unit,
) {
    val toggle = PlayCopy.toggle(state.sending, state.settling, state.playEnabled)
    TextButton(
        onClick = { onToggle(!state.playEnabled) },
        enabled = toggle.enabled,
    ) {
        Text(toggle.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 记得和注入溯源从这里进。点开一块时把另一块关上。
 */
@Composable
private fun ChatOverflow(
    memoryCount: Int,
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
                text = { Text(ChatBarCopy.memory(memoryCount, panels.memory)) },
                onClick = { pick(OpenPanels(memory = !panels.memory, trace = false)) },
            )
            DropdownMenuItem(
                text = { Text(ChatBarCopy.trace(panels.trace)) },
                onClick = { pick(OpenPanels(memory = false, trace = !panels.trace)) },
            )
        }
    }
}
