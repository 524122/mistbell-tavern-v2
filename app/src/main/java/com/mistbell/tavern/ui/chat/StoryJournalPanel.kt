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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.data.memory.FactStatus
import com.mistbell.tavern.data.memory.MemoryFact

/**
 * 故事记录：经历、已知线索、状态变化、判定历史与记得的事。
 *
 * 玩家在故事现场聊天，在故事记录里回看发生过什么，锁定与解锁也在这里做。
 * 面板限高并能滚动：条目多的时候在面板里滚，不盖住输入栏。
 */
@Composable
internal fun StoryJournalPanel(
    state: ChatUiState,
    onLock: (Long) -> Unit,
    maxHeight: Dp,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                // 限高要在外层：限高之内再套 padding，卡片加上 padding 会比预算高一截。
                .heightIn(max = maxHeight)
                .padding(horizontal = 16.dp),
    ) {
        Column(
            // 先限高再滚动：条目多过预算时，下一行在面板里滚出来，而不是被输入栏切掉。
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.journal.forEach { section ->
                Text(section.title, style = MaterialTheme.typography.titleSmall)
                section.lines.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("记忆", style = MaterialTheme.typography.titleSmall)
            if (state.branchMemories().isEmpty()) {
                Text("还没有记住的事。", style = MaterialTheme.typography.bodySmall)
            } else {
                state.branchMemories().forEach { fact -> MemoryRow(fact, onLock) }
            }
        }
    }
}

/** 一条记得的事。锁定与解锁都在这里做。 */
@Composable
private fun MemoryRow(
    fact: MemoryFact,
    onLock: (Long) -> Unit,
) {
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
