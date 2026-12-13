package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.snapshotFlow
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
            // 边到边窗口里 adjustResize 不再缩放窗口，软键盘会直接盖住输入栏。
            // 先把 Scaffold 给的内边距消费掉，再只补剩下的键盘高度，免得导航栏被算两遍。
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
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
    val listState = rememberLazyListState()
    // 用户手动往上翻之后不再把他拽回底部；贴底时才跟着新消息和流式文本走。
    val stickToBottom = remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, canScrollForward) ->
                if (scrolling && canScrollForward) stickToBottom.value = false
                if (!canScrollForward) stickToBottom.value = true
            }
    }
    LaunchedEffect(state.messages.size, state.streamingText) {
        if (stickToBottom.value) listState.scrollToBottom()
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        if (state.messages.isEmpty() && state.streamingText.isEmpty()) {
            // 角色没有开场白时，进来不该是一屏空白。
            item {
                Text(
                    "还没有对话。说点什么开始吧。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                )
            }
        }
        items(state.messages, key = { it.id }) { message ->
            val parsed = if (message.role == "assistant") StoryOptions.parse(message.content) else null
            val latest = message.id == state.messages.lastOrNull()?.id && !state.sending
            MessageBubble(
                role = message.role,
                content = parsed?.prose ?: message.content,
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
    // 我和角色用不同底色：长对话里不能只靠左上角的小字标签区分谁在说话。
    val container =
        when (role) {
            "user" -> MaterialTheme.colorScheme.primaryContainer
            "assistant" -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceVariant
        }
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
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
        Column(
            // 面板自己限高并可滚动：事实多了不能把消息列表挤没。
            modifier = Modifier.padding(12.dp).heightIn(max = PANEL_MAX.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
        Column(
            // 溯源分段多了同理：限高可滚动，别把输入栏挤出屏幕。
            modifier = Modifier.padding(12.dp).heightIn(max = PANEL_MAX.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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

private const val PANEL_MAX = 240

private fun roleLabel(role: String): String =
    when (role) {
        "user" -> "我"
        "assistant" -> "角色"
        else -> "系统"
    }
