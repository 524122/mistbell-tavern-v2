package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.data.chat.BranchPoint

/**
 * 分支面板：这条路上还有别的选择，以及重新生成。
 *
 * 限高在外面、滚动在里面，和记忆面板、溯源面板同一套做法：
 * 面板变高时消息区被挤矮，输入栏不会被盖住。
 */
@Composable
internal fun BranchPanel(
    state: ChatUiState,
    onSwitch: (Long) -> Unit,
    onRechoose: (Long) -> Unit,
    onRegenerate: (Long?) -> Unit,
    maxHeight: Dp,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(BranchCopy.TITLE, style = MaterialTheme.typography.titleSmall)
            state.branchNotice?.let { notice ->
                Text(notice, style = MaterialTheme.typography.bodySmall)
            }
            if (state.branchPoints.isEmpty()) {
                Text(BranchCopy.EMPTY, style = MaterialTheme.typography.bodySmall)
            } else {
                state.branchPoints.forEach { point ->
                    BranchPointRow(point, onSwitch, onRechoose, onRegenerate)
                }
            }
            if (state.canRegenerate) {
                TextButton(onClick = { onRegenerate(null) }) { Text(BranchCopy.REGENERATE_LAST) }
            }
        }
    }
}

/** 一个分叉点：这里还有别的路，可以切过去，也可以回到这里重新选。 */
@Composable
private fun BranchPointRow(
    point: BranchPoint,
    onSwitch: (Long) -> Unit,
    onRechoose: (Long) -> Unit,
    onRegenerate: (Long?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = BranchCopy.option(point.role, point.preview),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (point.options.size > 1) {
            Text(BranchCopy.OTHER_ROAD, style = MaterialTheme.typography.bodySmall)
            point.options.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = BranchCopy.option(option.role, option.preview),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (option.current) {
                        Text(BranchCopy.CURRENT, style = MaterialTheme.typography.labelSmall)
                    } else {
                        TextButton(onClick = { onSwitch(option.messageId) }) { Text(BranchCopy.SWITCH) }
                    }
                }
            }
        }
        if (point.canRechoose && point.forkId != null) {
            TextButton(onClick = { onRechoose(point.forkId) }) { Text(BranchCopy.RECHOOSE) }
        } else if (!point.canRechoose) {
            TextButton(onClick = { onRegenerate(point.messageId) }) { Text(BranchCopy.REGENERATE) }
        }
    }
}

/**
 * 面板的入口。
 *
 * 没有别的路、也不能重新生成时不占位置：入口只在真的有东西可选时出现。
 */
@Composable
internal fun BranchEntry(
    count: Int,
    canRegenerate: Boolean,
    open: Boolean,
    onToggle: () -> Unit,
) {
    if (count == 0 && !canRegenerate && !open) return
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        TextButton(onClick = onToggle) {
            Text(if (open) BranchCopy.HIDE else BranchCopy.entry(count))
        }
    }
}
