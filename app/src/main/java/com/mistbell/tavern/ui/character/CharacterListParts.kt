package com.mistbell.tavern.ui.character

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mistbell.tavern.data.interop.CardParser
import com.mistbell.tavern.data.local.entity.CharacterEntity

// 欢迎卡上的主按钮是一块暖色，和主题的 primary 底色错开，不进全局色板。
private const val WELCOME_BUTTON_CONTAINER = 0xFFE7D4AA
private const val WELCOME_BUTTON_CONTENT = 0xFF263B32

/**
 * 列表页头部：欢迎卡、标题、搜索框、提示。
 */
@Composable
internal fun CharacterListHeader(
    state: CharacterListState,
    shownCount: Int,
    noMatches: Boolean,
    onSearchChange: (String) -> Unit,
    actions: CharacterActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (CharacterListFeedback.showFullWelcome(state.characters.size)) {
            WelcomeCard(actions)
        } else {
            CompactWelcome(actions)
        }
        BuiltInStorySection(entries = state.builtInStories, onStart = actions.onStartBuiltIn)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("我的角色", style = MaterialTheme.typography.titleLarge)
            Text(
                CharacterListFeedback.countLabel(shownCount),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索角色或设定") },
            leadingIcon = { Text("⌕", style = MaterialTheme.typography.titleLarge) },
        )
        HeaderNotices(state = state, noMatches = noMatches)
    }
}

/**
 * 欢迎卡：欢迎语和创建/导入按钮。
 */
@Composable
private fun WelcomeCard(actions: CharacterActions) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "你的故事，由你开场",
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                "选一位角色，开始一段新的角色扮演。",
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = actions.onCreate,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = Color(WELCOME_BUTTON_CONTAINER),
                            contentColor = Color(WELCOME_BUTTON_CONTENT),
                        ),
                ) {
                    Text("创建角色")
                }
                TextButton(
                    onClick = actions.onImport,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    Text("导入角色卡")
                }
            }
        }
    }
}

/**
 * 已经有角色时，创建和导入收成一行，把屏幕让给列表。
 */
@Composable
private fun CompactWelcome(actions: CharacterActions) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = actions.onCreate, modifier = Modifier.weight(1f)) { Text("创建角色") }
        TextButton(onClick = actions.onImport, modifier = Modifier.weight(1f)) { Text("导入角色卡") }
    }
}

/**
 * 顶部提示：导入错误、导出结果、空列表/无匹配提示。
 *
 * 提示单独占满一行。贴在搜索框下沿、又从屏幕左缘起笔时，第一个字会被裁掉。
 */
@Composable
private fun HeaderNotices(
    state: CharacterListState,
    noMatches: Boolean,
) {
    state.storyError?.let {
        NoticeLine(it, MaterialTheme.colorScheme.error)
    }
    state.importError?.let {
        NoticeLine(it, MaterialTheme.colorScheme.error)
    }
    state.exportNotice?.let { notice ->
        val color = if (notice.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        NoticeLine(notice.text, color)
    }
    if (state.characters.isEmpty()) {
        Text(
            "还没有角色。创建一位角色，或从右上角导入角色卡。",
            style = MaterialTheme.typography.bodyMedium,
        )
    } else if (noMatches) {
        Text("没有找到匹配的角色。", style = MaterialTheme.typography.bodyMedium)
    }
}

/** 导出和导入的结果独占一行，避免贴着搜索框时把第一个字裁掉。 */
@Composable
private fun NoticeLine(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 列表中的一行角色。
 */
@Composable
internal fun CharacterRow(
    character: CharacterEntity,
    actions: CharacterActions,
) {
    val card = remember(character.cardJson) { runCatching { CardParser.parse(character.cardJson) }.getOrNull() }
    val description = card?.description.orEmpty().ifBlank { card?.scenario.orEmpty() }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CharacterRowHeader(character = character, tags = card?.tags.orEmpty(), actions = actions)
            Text(
                text = description.ifBlank { "开始一段新的角色扮演。" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { actions.onOpenChat(character.id) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("进入角色扮演")
            }
        }
    }
}

/**
 * 行的左半部分：头像、名字、标签。
 */
@Composable
private fun CharacterRowHeader(
    character: CharacterEntity,
    tags: List<String>,
    actions: CharacterActions,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.size(54.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    character.name.take(1),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(character.name, style = MaterialTheme.typography.titleMedium)
            Text(
                tags.take(2).joinToString(" · ").ifBlank { "角色" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CharacterRowMenu(character = character, actions = actions)
    }
}

/**
 * 行右上角的菜单按钮。
 */
@Composable
private fun CharacterRowMenu(
    character: CharacterEntity,
    actions: CharacterActions,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // 旋转后确认框还在。没点删除之前，对话和立绘都不能动。
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // 先收起菜单再执行动作：删除会让这一行离开列表，菜单不该留在半空。
    val pick = { action: () -> Unit ->
        menuExpanded = false
        action()
    }
    Box {
        TextButton(onClick = { menuExpanded = true }) { Text("···") }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(text = { Text("编辑角色") }, onClick = { pick { actions.onEdit(character.id) } })
            DropdownMenuItem(text = { Text("导出角色卡") }, onClick = { pick { actions.onExport(character) } })
            DropdownMenuItem(text = { Text("删除角色") }, onClick = { pick { confirmDelete = true } })
        }
    }
    if (confirmDelete) {
        DeleteCharacterDialog(
            name = character.name,
            onConfirm = {
                confirmDelete = false
                actions.onDelete(character.id)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/**
 * 点「删除角色」只打开这一层。取消、返回和点外面都不删。
 */
@Composable
private fun DeleteCharacterDialog(
    name: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(CharacterDeleteCopy.title(name)) },
        text = { Text(CharacterDeleteCopy.BODY) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(CharacterDeleteCopy.CONFIRM, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(CharacterDeleteCopy.DISMISS) }
        },
    )
}
