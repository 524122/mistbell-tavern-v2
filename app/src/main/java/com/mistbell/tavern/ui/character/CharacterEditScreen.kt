package com.mistbell.tavern.ui.character

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 角色编辑：改的是卡本身的字段，改完按 CCv2/CCv3 的形状存回去。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterEditScreen(
    container: AppContainer,
    characterId: Long,
    onBack: () -> Unit,
) {
    val viewModel: CharacterEditViewModel =
        viewModel(
            factory = viewModelFactory { CharacterEditViewModel(container.characterRepository) },
        )
    val card by viewModel.card.collectAsStateWithLifecycle()
    val nameError by viewModel.nameError.collectAsStateWithLifecycle()
    LaunchedEffect(characterId) { viewModel.load(characterId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (characterId == 0L) "新建角色" else "编辑角色") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = { TextButton(onClick = { viewModel.save { onBack() } }) { Text("保存") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CharacterForm(card = card, nameError = nameError, onChange = viewModel::update)
        }
    }
}

@Composable
private fun CharacterForm(
    card: CharacterCard,
    nameError: String?,
    onChange: ((CharacterCard) -> CharacterCard) -> Unit,
) {
    CardField("名字", card.name, singleLine = true, error = nameError) { value -> onChange { it.copy(name = value) } }
    CardField("角色描述", card.description) { value -> onChange { it.copy(description = value) } }
    CardField("性格", card.personality) { value -> onChange { it.copy(personality = value) } }
    CardField("场景", card.scenario) { value -> onChange { it.copy(scenario = value) } }
    CardField("开场白", card.firstMessage) { value -> onChange { it.copy(firstMessage = value) } }
    CardField("对话示例", card.exampleMessage) { value -> onChange { it.copy(exampleMessage = value) } }
    CardField("系统提示", card.systemPrompt) { value -> onChange { it.copy(systemPrompt = value) } }
    CardField("后置指令", card.postHistoryInstructions) { value ->
        onChange { it.copy(postHistoryInstructions = value) }
    }
    CardField("标签", card.tags.joinToString(",")) { value ->
        onChange { it.copy(tags = value.split(",").map { tag -> tag.trim() }.filter { tag -> tag.isNotEmpty() }) }
    }
}

@Composable
private fun CardField(
    label: String,
    value: String,
    singleLine: Boolean = false,
    error: String? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = singleLine,
        isError = error != null,
        // 没有错误就不占 supportingText 的位置：空插槽照样把表单撑长。
        supportingText = if (error == null) null else ({ Text(error) }),
        modifier = Modifier.fillMaxWidth(),
    )
}
