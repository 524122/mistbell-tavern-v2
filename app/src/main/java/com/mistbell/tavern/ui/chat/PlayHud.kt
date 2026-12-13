package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.PlayCopy
import com.mistbell.tavern.capability.PlayRow
import com.mistbell.tavern.capability.StateType

private const val EXPANDED_MAX = 240

/**
 * 玩法条要画的东西。收成一个参数，避免 [PlayHud] 的参数个数越过检查。
 */
data class PlayHudState(
    val rows: List<PlayRow> = emptyList(),
    val checkText: String? = null,
    val notice: String? = null,
    val checkPending: Boolean = false,
    val enabled: Boolean = true,
)

/**
 * 宿主画的玩法条。只有玩法开着才组合进来。
 *
 * 收起状态留在这次组合里。玩法关掉后函数不再组合，再打开会回到收起。
 * 待叙述的判定即使收起也显示。已经讲过的判定要展开才看得到，免得刚进聊天就以为它还在影响故事。
 */
@Composable
fun PlayHud(
    state: PlayHudState,
    onWrite: (String, String) -> Unit,
    onProbe: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(PlayCopy.INTRO, style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                PlayCopy.summary(state.rows),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            // 主动作放在收起状态也能点到的地方：原先它排在可滚动区域的最下面，
            // 展开后要在状态行里翻两次才看得到。
            TextButton(onClick = onProbe, enabled = state.enabled) { Text(BuiltInPlay.CHECK_NAME) }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起" else "展开")
            }
        }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (state.checkPending || expanded) {
            CheckLine(state.checkText)
        }
        if (expanded) {
            PlayBody(state, onWrite)
        }
    }
}

@Composable
private fun CheckLine(checkText: String?) {
    if (checkText.isNullOrBlank()) return
    Text(checkText, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun PlayBody(
    state: PlayHudState,
    onWrite: (String, String) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = EXPANDED_MAX.dp)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(PlayCopy.PROBE, style = MaterialTheme.typography.bodySmall)
        state.rows.filter { !it.retired }.forEach { row ->
            PlayRowBlock(row, state.enabled, onWrite)
        }
    }
}

@Composable
private fun PlayRowBlock(
    row: PlayRow,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
) {
    Text(row.label + " " + PlayCopy.status(row), style = MaterialTheme.typography.bodyMedium)
    val min = row.min
    val max = row.max
    if (row.type == StateType.NUMBER && min != null && max != null) {
        ProgressBar(min, max, row.value)
    }
    when {
        row.playerWritable && row.type == StateType.NUMBER -> NumberWriter(row, enabled, onWrite)
        row.playerWritable && row.type == StateType.ENUM -> {
            Hint(row)
            EnumWriter(row, enabled, onWrite)
        }
        row.playerWritable && row.type == StateType.SET -> {
            Hint(row)
            SetWriter(row, enabled, onWrite)
        }
        else -> Hint(row)
    }
}

@Composable
private fun Hint(row: PlayRow) {
    Text(PlayCopy.hint(row), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun NumberWriter(
    row: PlayRow,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
) {
    var draft by remember(row.path) { mutableStateOf("") }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = draft,
            onValueChange = { raw -> draft = raw.filter { it.isDigit() } },
            label = { Text(row.label) },
            supportingText = { Text(PlayCopy.hint(row)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
            enabled = enabled,
            singleLine = true,
        )
        Button(
            onClick = {
                val written = draft.toLongOrNull()?.toString()
                if (written != null) {
                    onWrite(row.path, written)
                    draft = ""
                }
            },
            enabled = enabled && draft.isNotEmpty(),
        ) { Text("记下") }
    }
}

@Composable
private fun EnumWriter(
    row: PlayRow,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
) {
    // 成员多或字号大时一行放不下：横着滚，别把后面的按钮挤成看不清的一条。
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        row.members.forEach { member ->
            ChoiceButton(
                label = BuiltInPlay.choiceLabel(member),
                selected = row.value == member,
                enabled = enabled,
                onClick = { onWrite(row.path, member) },
            )
        }
    }
}

@Composable
private fun SetWriter(
    row: PlayRow,
    enabled: Boolean,
    onWrite: (String, String) -> Unit,
) {
    val selected = row.value.split(',').filter { it.isNotEmpty() }.toSet()
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        row.members.forEach { member ->
            val on = member in selected
            val next = if (on) selected - member else selected + member
            ChoiceButton(
                label = BuiltInPlay.choiceLabel(member),
                selected = on,
                enabled = enabled,
                onClick = { onWrite(row.path, next.sorted().joinToString(",")) },
            )
        }
    }
}

@Composable
private fun ChoiceButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(onClick = onClick, enabled = enabled) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) }
    }
}

@Composable
private fun ProgressBar(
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
