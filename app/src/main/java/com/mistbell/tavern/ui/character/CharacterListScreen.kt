package com.mistbell.tavern.ui.character

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 列表与行上的动作，打包成一个对象免得函数签名太长。
 */
private data class CharacterActions(
    val onCreate: () -> Unit,
    val onOpenChat: (Long) -> Unit,
    val onEdit: (Long) -> Unit,
    val onExport: (CharacterEntity) -> Unit,
    val onDelete: (Long) -> Unit,
)

/**
 * 角色列表：导入卡、导出卡、新建、进入对话。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterListScreen(
    container: AppContainer,
    onOpenChat: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val viewModel: CharacterListViewModel =
        viewModel(
            factory =
                viewModelFactory {
                    CharacterListViewModel(
                        container.characterRepository,
                        container.worldBookRepository,
                        container.avatarStore,
                        container::awaitImportRecovery,
                    )
                },
        )
    val characters by viewModel.characters.collectAsStateWithLifecycle()
    val importError by viewModel.importError.collectAsStateWithLifecycle()
    val exportNotice by viewModel.exportNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingExportId by remember { mutableStateOf(0L) }

    val importLauncher = rememberImportLauncher { uri -> viewModel.importCard(context.contentResolver, uri) }
    val exportLauncher =
        rememberExportLauncher { uri ->
            viewModel.exportCard(context.contentResolver, pendingExportId, uri)
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("角色") },
                actions = {
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("image/png", "application/json")) }) {
                        Text("导入")
                    }
                    OutlinedButton(onClick = onOpenSettings) { Text("设置") }
                },
            )
        },
    ) { padding ->
        CharacterListContent(
            characters = characters,
            importError = importError,
            exportNotice = exportNotice,
            padding = padding,
            actions =
                CharacterActions(
                    onCreate = { onEdit(0L) },
                    onOpenChat = onOpenChat,
                    onEdit = onEdit,
                    onExport = { character ->
                        pendingExportId = character.id
                        exportLauncher.launch(exportFileName(character.name))
                    },
                    onDelete = viewModel::delete,
                ),
        )
    }
}

@Composable
private fun CharacterListContent(
    characters: List<CharacterEntity>,
    importError: String?,
    exportNotice: ExportNotice?,
    padding: PaddingValues,
    actions: CharacterActions,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(onClick = actions.onCreate) { Text("新建角色") }
        importError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        exportNotice?.let { notice ->
            val color =
                if (notice.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            Text(notice.text, color = color, style = MaterialTheme.typography.bodySmall)
        }
        if (characters.isEmpty()) {
            Text("还没有角色。导入一张酒馆卡，或新建一个。", style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(characters, key = { it.id }) { character ->
                CharacterRow(
                    name = character.name,
                    onChat = { actions.onOpenChat(character.id) },
                    onEdit = { actions.onEdit(character.id) },
                    onExport = { actions.onExport(character) },
                    onDelete = { actions.onDelete(character.id) },
                )
            }
        }
    }
}

@Composable
private fun CharacterRow(
    name: String,
    onChat: () -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onChat) { Text("对话") }
                OutlinedButton(onClick = onEdit) { Text("编辑") }
                OutlinedButton(onClick = onExport) { Text("导出") }
                OutlinedButton(onClick = onDelete) { Text("删除") }
            }
        }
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
