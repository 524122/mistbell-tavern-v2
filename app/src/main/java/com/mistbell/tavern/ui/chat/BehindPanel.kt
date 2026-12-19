package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 幕后详情：这一次模型到底看到了什么。
 *
 * 注入溯源、预算占用、判定明细与原始记忆都在这里。
 * 玩家排查「为什么它这么说」时看这一块，不影响故事现场。
 */
@Composable
internal fun BehindPanel(
    state: ChatUiState,
    maxHeight: Dp,
) {
    val lines = BehindDetails.lines(state.trace, state.memories, state.checks, state.contextTokens)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                // 限高要在外层：限高之内再套 padding，卡片加上 padding 会比预算高一截。
                .heightIn(max = maxHeight)
                .padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (lines.isEmpty()) {
                Text("还没有发过消息。", style = MaterialTheme.typography.bodySmall)
            } else {
                lines.forEach { line ->
                    Text(line.title, style = MaterialTheme.typography.titleSmall)
                    Text(line.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
