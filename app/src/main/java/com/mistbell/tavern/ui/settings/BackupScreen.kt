package com.mistbell.tavern.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mistbell.tavern.data.backup.BackupArchive
import com.mistbell.tavern.data.backup.RestoreMode
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 备份与恢复页。
 *
 * 两个动作：把本机的故事导成一份文件，或者把一份文件读回本机。
 * 读回来的文件先只读不改，确认了才写库。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val viewModel: BackupViewModel =
        viewModel(
            factory = viewModelFactory { BackupViewModel(container.backupRepository) },
        )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmOverwrite by remember { mutableStateOf(false) }

    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupArchive.MIME_TYPE)) { uri ->
            uri?.let { viewModel.export(context.contentResolver, it) }
        }
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { viewModel.pick(context.contentResolver, it) }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("备份与恢复") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        BackupContent(
            state = state,
            padding = padding,
            actions =
                BackupActions(
                    onExport = { exportLauncher.launch(backupFileName()) },
                    onPick = {
                        importLauncher.launch(arrayOf(BackupArchive.MIME_TYPE, "application/octet-stream"))
                    },
                    onMerge = { viewModel.restore(RestoreMode.MERGE) },
                    onOverwrite = { confirmOverwrite = true },
                    onDismiss = viewModel::dismissPending,
                ),
        )
    }

    if (confirmOverwrite) {
        OverwriteDialog(
            state = state,
            onConfirm = {
                confirmOverwrite = false
                viewModel.restore(RestoreMode.OVERWRITE)
            },
            onDismiss = { confirmOverwrite = false },
        )
    }
}

/**
 * 页面上的动作，合成一个参数免得函数签名太长。
 */
private data class BackupActions(
    val onExport: () -> Unit,
    val onPick: () -> Unit,
    val onMerge: () -> Unit,
    val onOverwrite: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun BackupContent(
    state: BackupUiState,
    padding: PaddingValues,
    actions: BackupActions,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.notice?.let { notice ->
            Text(
                text = notice,
                color =
                    if (state.noticeIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
        }
        ExportCard(
            busy = state.busy,
            onExport = actions.onExport,
        )
        ImportCard(
            state = state,
            onPick = actions.onPick,
            onMerge = actions.onMerge,
            onOverwrite = actions.onOverwrite,
            onDismiss = actions.onDismiss,
        )
        BackupNoteCard()
    }
}

@Composable
private fun ExportCard(
    busy: Boolean,
    onExport: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("导出备份", style = MaterialTheme.typography.titleMedium)
            Text(
                "把角色、立绘、会话与消息树、当前分支、世界书、记忆与锁定、场景、行动、判定和公开设置写进一个文件。",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onExport, enabled = !busy) { Text("导出备份文件") }
        }
    }
}

@Composable
private fun ImportCard(
    state: BackupUiState,
    onPick: () -> Unit,
    onMerge: () -> Unit,
    onOverwrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("恢复备份", style = MaterialTheme.typography.titleMedium)
            Text(
                "先读文件，确认内容没问题再恢复。合并会保留本机已有的故事；覆盖会先清空本机内容。",
                style = MaterialTheme.typography.bodySmall,
            )
            val pending = state.pending
            if (pending == null) {
                OutlinedButton(onClick = onPick, enabled = !state.busy) { Text("选择备份文件") }
            } else {
                Text(
                    "这份备份里有 " + pending.characters + " 个角色、" +
                        pending.conversations + " 个会话、" +
                        pending.messages + " 条消息、" +
                        pending.memories + " 条记忆。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onMerge, enabled = !state.busy) { Text("合并恢复") }
                    OutlinedButton(onClick = onOverwrite, enabled = !state.busy) { Text("覆盖恢复") }
                    TextButton(onClick = onDismiss, enabled = !state.busy) { Text("放弃") }
                }
            }
        }
    }
}

@Composable
private fun BackupNoteCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("备份里没有什么", style = MaterialTheme.typography.titleMedium)
            Text(
                "模型提供商的 API key 存在系统密钥库里，不进备份，也不会写进导出的文件。" +
                    "接口地址与模型名是这台设备上的设置，恢复后要自己再填。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * 覆盖恢复的二次确认。
 *
 * 这一步会清掉本机已有的故事，说清楚会删什么再让人按。
 */
@Composable
private fun OverwriteDialog(
    state: BackupUiState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("覆盖恢复") },
        text = {
            Text(
                "覆盖恢复会先清空本机现有的 " +
                    state.localCharacters + " 个角色、" +
                    state.localConversations + " 个会话和它们的记忆，" +
                    "再写入备份里的内容。这个动作不能撤销。",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("清空并恢复") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 导出文件名：带时间，别和上一份混在一起。 */
private fun backupFileName(): String {
    val stamp =
        java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
    return "mistbell-backup-" + stamp + ".zip"
}
