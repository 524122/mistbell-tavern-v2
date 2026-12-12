package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.host.PlayAction
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 聊天页：消息列表 + 输入框 + 注入溯源面板。
 *
 * 普通聊天是默认。玩法关掉时不画 HUD，提示词里也不带状态和判定。
 * 打开之后才出现可收起的状态栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    container: AppContainer,
    characterId: Long,
    onBack: () -> Unit,
) {
    val viewModel: ChatViewModel =
        viewModel(
            factory =
                viewModelFactory {
                    ChatViewModel(
                        container.characterRepository,
                        container.turnRunner,
                    )
                },
        )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showTrace by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    LaunchedEffect(characterId) { viewModel.load(characterId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.characterName.ifBlank { "对话" }) },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    PlayToggle(state) { enabled -> viewModel.play(PlayAction.SetEnabled(enabled)) }
                    TextButton(onClick = { showMemory = !showMemory }) { Text("记得 " + state.memories.size) }
                    TextButton(onClick = { showTrace = !showTrace }) { Text("注入溯源") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            PlayBar(state, viewModel)
            MessageList(
                state = state,
                onChoose = { label ->
                    viewModel.onInputChange(label)
                    viewModel.send()
                },
                modifier = Modifier.weight(1f),
            )
            state.error?.let { ErrorBanner(it) }
            if (showMemory) MemoryPanel(memories = state.memories, onLock = viewModel::lock)
            if (showTrace) TracePanel(state.trace)
            InputBar(state = state, viewModel = viewModel)
        }
    }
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
    ) { Text(toggle.label) }
}

/**
 * 普通聊天不画这条。打开玩法之后，提示词才同时带上状态和判定。
 */
@Composable
private fun PlayBar(
    state: ChatUiState,
    viewModel: ChatViewModel,
) {
    if (!state.playEnabled) return
    PlayHud(
        state =
            PlayHudState(
                rows = state.playRows,
                checkText = state.checkText,
                notice = state.playNotice,
                checkPending = state.checkPending,
                enabled = !state.sending && !state.settling,
            ),
        onWrite = { path, value -> viewModel.play(PlayAction.Write(path, value)) },
        onProbe = { viewModel.play(PlayAction.Probe) },
    )
}

@Composable
private fun MessageList(
    state: ChatUiState,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        items(state.messages, key = { it.id }) { message ->
            val parsed = if (message.role == "assistant") StoryOptions.parse(message.content) else null
            val latest = message.id == state.messages.lastOrNull()?.id && !state.sending
            MessageBubble(
                role = message.role,
                // 选项块没解析出来时，标记换成一句说明，原文一个字不动。
                content = parsed?.let { optionsDisplay(it.prose, it) } ?: message.content,
                choices = if (latest && parsed != null && parsed.parsed) parsed.choices else emptyList(),
                onChoose = onChoose,
            )
        }
        if (state.streamingText.isNotEmpty()) {
            item { MessageBubble(role = "assistant", content = state.streamingText) }
        }
    }
}

@Composable
private fun MessageBubble(
    role: String,
    content: String,
    choices: List<String> = emptyList(),
    onChoose: (String) -> Unit = {},
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(roleLabel(role), style = MaterialTheme.typography.labelMedium)
            Text(content, style = MaterialTheme.typography.bodyMedium)
            choices.forEach { choice ->
                OutlinedButton(onClick = { onChoose(choice) }) { Text(choice) }
            }
        }
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun MemoryPanel(
    memories: List<MemoryFact>,
    onLock: (Long) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (memories.isEmpty()) {
                Text("还没有记住的事。", style = MaterialTheme.typography.bodySmall)
            } else {
                memories.forEach { fact ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = fact.rawText.ifBlank { fact.subject + " " + fact.objectText },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { onLock(fact.id) }) {
                            Text(if (fact.status == FactStatus.LOCKED) "已锁定" else "锁定")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TracePanel(trace: InjectionTrace?) {
    Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (trace == null) {
                Text("还没有发送过消息。", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("注入溯源 · " + trace.summary(), style = MaterialTheme.typography.titleSmall)
                trace.segments.forEach { segment ->
                    Text(
                        text = segment.label + "（" + segment.source + "）· " + segment.tokens + " token",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun InputBar(
    state: ChatUiState,
    viewModel: ChatViewModel,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = state.input,
            onValueChange = viewModel::onInputChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("说点什么") },
            maxLines = 4,
        )
        if (state.sending) {
            OutlinedButton(onClick = viewModel::stop) { Text("停止") }
        } else {
            Button(onClick = viewModel::send) { Text("发送") }
        }
    }
}

private fun roleLabel(role: String): String =
    when (role) {
        "user" -> "我"
        "assistant" -> "角色"
        else -> "系统"
    }
