package com.mistbell.tavern.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.di.AppContainer
import com.mistbell.tavern.ui.viewModelFactory

/**
 * 提供商表单的字段。
 */
private data class ProviderFormState(
    val name: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val apiKey: String = "",
)

/**
 * 列表与表单的动作，合成一个参数免得函数签名太长。
 */
private data class ProviderActions(
    val onFormChange: (ProviderFormState) -> Unit,
    val onEdit: (ProviderEntity) -> Unit,
    val onDelete: (Long) -> Unit,
    val onSave: () -> Unit,
    val urlError: String?,
)

/**
 * 提供商设置：填接口地址、模型名与 API key。
 *
 * API key 只进 Keystore，列表里不显示密文。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenBackup: () -> Unit,
) {
    val viewModel: ProviderSettingsViewModel =
        viewModel(
            factory = viewModelFactory { ProviderSettingsViewModel(container.providerRepository) },
        )
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val urlError by viewModel.urlError.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ProviderEntity?>(null) }
    var form by remember { mutableStateOf(ProviderFormState()) }
    // 表单序号：换编辑对象、存完回到新建，序号都变一次，表单里的明文状态跟着重来。
    // 只看编辑对象的编号不够：新建时它一直是 0，连续新建两个就会带着明文。
    var formSerial by remember { mutableIntStateOf(0) }

    LaunchedEffect(editing) {
        editing?.let { form = ProviderFormState(name = it.name, baseUrl = it.baseUrl, model = it.model) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = { TextButton(onClick = onOpenBackup) { Text("备份") } },
            )
        },
    ) { padding ->
        ProviderSettingsContent(
            providers = providers,
            form = form,
            // 表单换了就要重来一次：明文状态不能从一个提供商带到另一个。
            resetKey = formSerial.toLong(),
            padding = padding,
            actions =
                ProviderActions(
                    onFormChange = {
                        form = it
                        viewModel.clearUrlError()
                    },
                    onEdit = {
                        editing = it
                        formSerial += 1
                        viewModel.clearUrlError()
                    },
                    onDelete = viewModel::delete,
                    onSave = {
                        // 地址不合法时留下表单。存成之后回到新建，明文状态也跟着重新遮罩。
                        if (viewModel.save(providerFromForm(editing, form), form.apiKey)) {
                            editing = null
                            form = ProviderFormState()
                            formSerial += 1
                        }
                    },
                    urlError = urlError,
                ),
        )
    }
}

private fun providerFromForm(
    editing: ProviderEntity?,
    form: ProviderFormState,
): ProviderEntity =
    ProviderEntity(
        id = editing?.id ?: 0L,
        name = form.name.ifBlank { "默认提供商" },
        baseUrl = form.baseUrl,
        model = form.model,
        enabled = editing?.enabled ?: true,
        createdAt = editing?.createdAt ?: System.currentTimeMillis(),
        contextTokens = editing?.contextTokens ?: ProviderEntity.DEFAULT_CONTEXT_TOKENS,
    )

@Composable
private fun ProviderSettingsContent(
    providers: List<ProviderEntity>,
    form: ProviderFormState,
    resetKey: Long,
    padding: PaddingValues,
    actions: ProviderActions,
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
        Text("模型提供商", style = MaterialTheme.typography.titleMedium)
        providers.forEach { provider ->
            ProviderRow(
                provider = provider,
                onEdit = { actions.onEdit(provider) },
                onDelete = { actions.onDelete(provider.id) },
            )
        }
        ProviderForm(
            form = form,
            resetKey = resetKey,
            urlError = actions.urlError,
            onChange = actions.onFormChange,
        )
        Button(onClick = actions.onSave) { Text("保存提供商") }
    }
}

@Composable
private fun ProviderRow(
    provider: ProviderEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(provider.name, style = MaterialTheme.typography.titleMedium)
            Text(provider.baseUrl + " · " + provider.model, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEdit) { Text("编辑") }
                OutlinedButton(onClick = onDelete) { Text("删除") }
            }
        }
    }
}

@Composable
private fun ProviderForm(
    form: ProviderFormState,
    resetKey: Long,
    urlError: String?,
    onChange: (ProviderFormState) -> Unit,
) {
    OutlinedTextField(
        value = form.name,
        onValueChange = { value -> onChange(form.copy(name = value)) },
        label = { Text("名称") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = form.baseUrl,
        onValueChange = { value -> onChange(form.copy(baseUrl = value)) },
        label = { Text("接口地址（例如 https://example.com/v1）") },
        singleLine = true,
        isError = urlError != null,
        supportingText = urlError?.let { message -> { Text(message) } },
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = form.model,
        onValueChange = { value -> onChange(form.copy(model = value)) },
        label = { Text("模型名") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    // 默认遮罩：Keystore 只保护存下来的密文，保护不了正在屏幕上显示的明文。
    // 录屏、投屏或旁人看一眼就泄露了，要看再点「显示」。
    // 换了一个提供商、或者存完回到新建，明文状态都跟着重来：
    // 不然上一个提供商的明文会留在新表单里。
    var showKey by remember(resetKey) { mutableStateOf(false) }
    OutlinedTextField(
        value = form.apiKey,
        onValueChange = { value -> onChange(form.copy(apiKey = value)) },
        label = { Text("API key（存进系统 Keystore）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") }
        },
    )
}
