package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.PlayRow
import com.mistbell.tavern.capability.StateType

/**
 * 宿主画的玩法条。
 *
 * 键值、进度、涨跌、可写表单和检定按钮都在这里。扩展不画自己的界面。
 */
@Composable
fun PlayHud(
    rows: List<PlayRow>,
    checkText: String?,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
    onProbe: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.filter { !it.retired }.forEach { row -> PlayRowLine(row) }
        rows.filter { it.playerWritable }.forEach { row -> PlayWriteField(row, enabled, onWrite) }
        Button(onClick = onProbe, enabled = enabled) { Text(BuiltInPlay.CHECK_NAME) }
        if (!checkText.isNullOrBlank()) Text(checkText)
    }
}

@Composable
private fun PlayRowLine(row: PlayRow) {
    val suffix = if (row.hidden) "（只给玩家看）" else ""
    Text(row.label + " " + shown(row.value) + suffix)
    val min = row.min
    val max = row.max
    if (row.type == StateType.NUMBER && min != null && max != null) {
        progress(min, max, row.value)
    }
    if (row.type == StateType.SET && row.value.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.value.split(',').forEach { part -> Text(part) }
        }
    }
}

@Composable
private fun PlayWriteField(
    row: PlayRow,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
) {
    var draft by remember(row.path) { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(row.label) },
            modifier = Modifier.weight(1f),
            enabled = enabled,
            singleLine = true,
        )
        Button(
            onClick = {
                onWrite(row.path, draft)
                draft = ""
            },
            enabled = enabled && draft.isNotBlank(),
        ) { Text("写入") }
    }
}

@Composable
private fun progress(
    min: Long,
    max: Long,
    value: String,
) {
    if (max <= min) return
    val span = (max - min).toFloat()
    val current = value.toLongOrNull()?.minus(min) ?: 0L
    LinearProgressIndicator(
        progress = { (current.toFloat() / span).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun shown(value: String): String = if (value.isEmpty()) "（无）" else value
