package com.mistbell.tavern.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.capability.scene.ActionOffer

/**
 * 输入框上方的行动行。只画宿主定义的规则行动，动作与公开风险分两行；
 * 结算与叙述期间禁用按钮，草稿和正文保留。没有行动时整行不占高度。
 */
@Composable
internal fun ActionBar(
    offers: List<ActionOffer>,
    enabled: Boolean,
    onAct: (ActionOffer) -> Unit,
) {
    if (offers.isEmpty()) return
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        offers.forEach { offer ->
            OutlinedButton(
                onClick = { onAct(offer) },
                enabled = enabled,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(offer.label, style = MaterialTheme.typography.labelLarge)
                    offer.risk?.let { risk -> Text(risk, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
