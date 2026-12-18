package com.mistbell.tavern.ui.character

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.story.BuiltInStory
import com.mistbell.tavern.ui.viewModelFactory

private val CARD_MIME_TYPES = arrayOf("image/png", "application/json")

internal data class CharacterActions(
    val onCreate: () -> Unit,
    val onImport: () -> Unit,
    val onOpenChat: (Long) -> Unit,
    val onEdit: (Long) -> Unit,
    val onExport: (CharacterEntity) -> Unit,
    val onDelete: (Long) -> Unit,
    val onStartBuiltIn: (String) -> Unit,
)

internal data class CharacterListState(
    val characters: List<CharacterEntity>,
    val importError: String?,
    val exportNotice: ExportNotice?,
    val builtInStories: List<BuiltInStory>,
    val storyError: String?,
    val searchQuery: String,
)

@Composable
fun CharacterListScreen(
    container: AppContainer,
    onOpenChat: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val viewModel = rememberCharacterListViewModel(container)
    val characters by viewModel.characters.collectAsStateWithLifecycle()
    val importError by viewModel.importError.collectAsStateWithLifecycle()
    val exportNotice by viewModel.exportNotice.collectAsStateWithLifecycle()
    val storyError by viewModel.storyError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 系统文件选择器打开期间 Activity 可能重建，普通 remember 会把待导出的角色 id 复位成 0，
    // 回来后导出的就不是刚才选的那一位。导出失败时 ViewModel 会给出提示，不会写坏文件。
    var pendingExportId by rememberSaveable { mutableStateOf(0L) }
    var searchQuery by remember { mutableStateOf("") }

    val importLauncher = rememberImportLauncher { uri -> viewModel.importCard(context.contentResolver, uri) }
    val exportLauncher =
        rememberExportLauncher { uri ->
            viewModel.exportCard(context.contentResolver, pendingExportId, uri)
        }
    val onImport = { importLauncher.launch(CARD_MIME_TYPES) }

    // 顶栏和列表必须是同一个布局里的上下两块：它们是 NavHost 内容槽里的兄弟节点时，
    // AnimatedContent 会把两者叠在同一位置，后画的列表把顶栏整个盖住，「设置」点不到。
    // Scaffold 顺带把状态栏和导航栏的内边距交给 innerPadding，标题不再压住系统时间。
    Scaffold(
        topBar = { CharacterListTopBar(onImport = onImport, onOpenSettings = onOpenSettings) },
    ) { padding ->
        CharacterListContent(
            state =
                CharacterListState(
                    characters,
                    importError,
                    exportNotice,
                    viewModel.builtInStories,
                    storyError,
                    searchQuery,
                ),
            onSearchChange = { searchQuery = it },
            actions =
                CharacterActions(
                    onCreate = { onEdit(0L) },
                    onImport = onImport,
                    onOpenChat = onOpenChat,
                    onEdit = onEdit,
                    onExport = { character ->
                        pendingExportId = character.id
                        exportLauncher.launch(exportFileName(character.name))
                    },
                    onDelete = viewModel::delete,
                    onStartBuiltIn = { key ->
                        viewModel.startBuiltInStory(key) { id -> onOpenChat(id) }
                    },
                ),
            modifier = Modifier.padding(padding),
        )
    }
}

@Composable
private fun rememberCharacterListViewModel(container: AppContainer): CharacterListViewModel =
    viewModel(
        factory =
            viewModelFactory {
                CharacterListViewModel(
                    container.characterRepository,
                    container.worldBookRepository,
                    container.avatarStore,
                    container.storyLauncher,
                    container::awaitImportRecovery,
                )
            },
    )

@Composable
private fun CharacterListContent(
    state: CharacterListState,
    onSearchChange: (String) -> Unit,
    actions: CharacterActions,
    modifier: Modifier = Modifier,
) {
    val filtered =
        remember(state.characters, state.searchQuery) { filterCharacters(state.characters, state.searchQuery) }
    // 左右留边：导出提示原先从屏幕左缘起笔，第一个字被裁掉。行与行之间留空，提示不再贴住下一张卡。
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            CharacterListHeader(
                state = state,
                shownCount = filtered.size,
                noMatches = filtered.isEmpty(),
                onSearchChange = onSearchChange,
                actions = actions,
            )
        }
        items(filtered, key = { it.id }) { character ->
            CharacterRow(character = character, actions = actions)
        }
    }
}

/**
 * 名字或卡面描述命中即保留；卡 JSON 解析失败的只按名字匹配。
 */
private fun filterCharacters(
    characters: List<CharacterEntity>,
    query: String,
): List<CharacterEntity> {
    val needle = query.trim()
    if (needle.isEmpty()) return characters
    return characters.filter { character ->
        character.name.contains(needle, ignoreCase = true) ||
            runCatching { CardParser.parse(character.cardJson)?.description }
                .getOrNull()
                ?.contains(needle, ignoreCase = true) == true
    }
}

@Composable
private fun rememberImportLauncher(onPicked: (Uri) -> Unit): ManagedActivityResultLauncher<Array<String>, Uri?> =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onPicked)
    }

@Composable
private fun rememberExportLauncher(onPicked: (Uri) -> Unit): ManagedActivityResultLauncher<String, Uri?> =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        uri?.let(onPicked)
    }

/**
 * 导出文件名：带角色名，非法字符换成下划线。
 */
private fun exportFileName(name: String): String {
    val safe = name.replace(Regex("[\\/:*?\"<>|]"), "_").trim()
    return (safe.ifBlank { "character" }) + ".png"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CharacterListTopBar(
    onImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    androidx.compose.material3.TopAppBar(
        title = {
            androidx.compose.foundation.layout.Column {
                androidx.compose.material3.Text(
                    "雾铃酒馆",
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                )
                androidx.compose.material3.Text(
                    "角色扮演，从这里开始",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        actions = {
            androidx.compose.material3.TextButton(onClick = onImport) { androidx.compose.material3.Text("导入") }
            androidx.compose.material3.TextButton(onClick = onOpenSettings) { androidx.compose.material3.Text("设置") }
        },
    )
}
