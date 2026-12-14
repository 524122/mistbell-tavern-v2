package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact
import com.mistbell.tavern.data.prompt.InjectionTrace
import com.mistbell.tavern.data.story.StoryOptions
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.host.PlayAction
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 聊天页：消息列表 + 输入框。记得和注入溯源从顶栏「更多」进。
 *
 * 没有场景条件时不画开关、默认体力和固定探路。
 * 已经写下的状态和还没讲完的判定仍留在消息上面，库里的开关原样保留。
 */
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
                    ChatViewModel(container.characterRepository, container.turnRunner)
                },
        )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var panels by remember { mutableStateOf(OpenPanels(memory = false, trace = false)) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val surface = storySurface(state.playRows, state.checkPending, state.playNotice)
    LaunchedEffect(characterId) { viewModel.load(characterId) }

    Scaffold(
        topBar = {
            ChatTopBar(
                state = state,
                panels = panels,
                onBack = onBack,
                onPanels = { next ->
                    // 浮动键盘不报底部高度，不能等布局让位；打开面板前先收起它。
                    if (ChatBack.hidesKeyboardForPanels(next)) {
                        ChatBack.dismiss(focusManager::clearFocus) { keyboard?.hide() }
                    }
                    panels = next
                },
            )
        },
    ) { padding ->
        Column(
            // 边到边窗口里 adjustResize 不再缩放窗口，软键盘会直接盖住输入栏。
            // 先把 Scaffold 给的内边距消费掉，再只补剩下的键盘高度，免得导航栏被算两遍。
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            // 输入栏放在可挤压区外面：键盘、玩法条和面板同时在场时，
            // 消息区可以被压矮，但输入栏永远留在屏幕里。
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val panelOpen = panels.memory || panels.trace
                val budget =
                    chatBudget(maxHeight, surface.showConsequences, panelOpen, state.error != null, keyboardOpen())
                Column(modifier = Modifier.fillMaxSize()) {
                    StoryChrome(surface, state, viewModel, budget.hud)
                    MessageList(
                        state = state,
                        onChoose = { label ->
                            viewModel.onInputChange(label)
                            viewModel.send()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    state.error?.let { ErrorBanner(it) }
                    if (panels.memory) MemoryPanel(state.memories, viewModel::lock, budget.panel)
                    if (panels.trace) TracePanel(state.trace, budget.panel)
                }
            }
            // 面板开着时点输入框是要接着说：收起面板，别让重新弹出的浮动键盘再盖住它。
            InputBar(state = state, viewModel = viewModel) { panels = OpenPanels(memory = false, trace = false) }
        }
    }
}

/**
 * 开关和探路只在 [StorySurface] 允许时出现。现在的场景条件不会把它们打开。
 * 已经发生的变化没有探路按钮，也不能从这里改数值。
 */
@Composable
private fun StoryChrome(
    surface: StorySurface,
    state: ChatUiState,
    viewModel: ChatViewModel,
    maxHeight: Dp,
) {
    if (surface.showSwitch) {
        TextButton(onClick = { viewModel.play(PlayAction.SetEnabled(!state.playEnabled)) }) {
            Text(if (state.playEnabled) ChatBarCopy.CLOSE_PLAY else ChatBarCopy.OPEN_PLAY)
        }
    }
    if (surface.showConsequences) {
        ConsequenceBar(state, surface.summary, maxHeight)
    }
    if (surface.showProbe) {
        TextButton(onClick = { viewModel.play(PlayAction.Probe) }) {
            Text(BuiltInPlay.CHECK_NAME)
        }
    }
}

/**
 * 已经发生的变化。没有探路按钮，也不能从这里改数值。
 * 待叙述的判定留在这里，下一轮仍由原来的结算讲一次，不重新掷。
 */
@Composable
private fun ConsequenceBar(
    state: ChatUiState,
    summary: String,
    maxHeight: Dp,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (summary.isNotEmpty()) {
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
        state.playNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (state.checkPending && !state.checkText.isNullOrBlank()) {
            Text(state.checkText, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MessageList(
    state: ChatUiState,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // 跟着列表状态一起存：列表位置能恢复、这个标记恢复不了。
    // 重建之后位置停在旧处、标记却回到贴底，下一条消息就把用户拽回底部。
    var stickToBottom by rememberSaveable { mutableStateOf(true) }
    // 视口变矮（键盘弹出、面板展开）时也要补滚：只盯着条数和流式文本，
    // 矮下来的那一截没人管，最后一条就停在屏幕中间。
    var viewportHeight by remember { mutableIntStateOf(0) }
    val followBottom =
        remember(listState) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // 用户自己往回翻才停止跟随：程序补滚不是用户上翻。
                    // 看的是真的滚动了多少：拖不动的时候不取消跟随。
                    if (userScrolledUp(source == NestedScrollSource.UserInput, consumed.y)) {
                        stickToBottom = false
                    }
                    return Offset.Zero
                }
            }
        }
    LaunchedEffect(listState, state.messages.size) {
        snapshotFlow {
            val info = listState.layoutInfo
            val loaded = state.messages.isNotEmpty() && info.totalItemsCount >= state.messages.size
            loaded to listState.canScrollForward
        }.collect { (loaded, canScrollForward) ->
            // 回到底部就恢复跟随。历史没加载出来时不算：
            // 空态占位会占满视口，那会把恢复出来的标记抹掉。
            if (atBottom(loaded, canScrollForward)) stickToBottom = true
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset }
            .collect { height -> viewportHeight = height }
    }
    LaunchedEffect(state.messages.size, state.streamingText, viewportHeight) {
        if (stickToBottom) listState.scrollToBottom()
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth().nestedScroll(followBottom),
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
    // 高度要卡住：预算里给横幅留的是固定高度，
    // 字体放大后两行更高的话，超出的部分会从消息区扣走。
    Box(modifier = Modifier.fillMaxWidth().heightIn(max = BANNER_MAX)) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MemoryPanel(
    memories: List<MemoryFact>,
    onLock: (Long) -> Unit,
    maxHeight: Dp,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                // 限高要在外层：限高之内再套 padding，卡片加上 padding 会比预算高一截，
                // 多出来的那一截会盖住输入栏，锁定按钮就被切成一条。
                .heightIn(max = maxHeight)
                .padding(horizontal = 16.dp),
    ) {
        Column(
            // 先限高再滚动：事实多过预算时，下一行在面板里滚出来，而不是被输入栏切掉。
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(12.dp),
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
private fun TracePanel(
    trace: InjectionTrace?,
    maxHeight: Dp,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                // 限高要在外层：限高之内再套 padding，卡片加上 padding 会比预算高一截。
                .heightIn(max = maxHeight)
                .padding(16.dp),
    ) {
        Column(
            // 先限高再滚动，和记忆面板一样：多出来的分段在面板里滚，不盖住输入栏。
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(12.dp),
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
    onInputFocused: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    HideKeyboardOnBack(focused)
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = state.input,
            onValueChange = viewModel::onInputChange,
            modifier =
                Modifier.weight(1f).onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onInputFocused()
                },
            placeholder = { Text("说点什么") },
            maxLines = 4,
        )
        if (state.sending) {
            OutlinedButton(onClick = viewModel::stop) { Text("停止") }
        } else {
            Button(onClick = viewModel::send, enabled = state.sendEnabled()) { Text("发送") }
        }
    }
}

private fun roleLabel(role: String): String =
    when (role) {
        "user" -> "我"
        "assistant" -> "角色"
        else -> "系统"
    }
