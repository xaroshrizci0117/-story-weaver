package com.storyweaver.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.ModelProvider
import com.storyweaver.app.network.WeaverApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProviderEditor(original: ModelProvider, isNew: Boolean, onClose: () -> Unit, save: (ModelProvider) -> Unit) {
    var draft by remember(original.id) { mutableStateOf(original) }
    var manual by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val ready = draft.baseUrl.isNotBlank() && draft.apiKey.isNotBlank()

    AlertDialog(onDismissRequest = onClose, title = { Text(if (isNew) "添加服务商" else "编辑服务商") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, singleLine = true,
                        label = { Text("名称") })
                }
                item {
                    OutlinedTextField(draft.baseUrl, { draft = draft.copy(baseUrl = it) }, singleLine = true,
                        enabled = !fetching, label = { Text("API 地址（含 /v1）") })
                }
                item {
                    OutlinedTextField(draft.apiKey, { draft = draft.copy(apiKey = it) }, singleLine = true,
                        enabled = !fetching, visualTransformation = PasswordVisualTransformation(), label = { Text("API Key") })
                }
                item {
                    TextButton(enabled = ready && !fetching, onClick = {
                        fetching = true
                        status = ""
                        val endpoint = draft.copy(baseUrl = draft.baseUrl.trim(), apiKey = draft.apiKey.trim())
                        scope.launch {
                            try {
                                val found = WeaverApi(endpoint).fetchModels()
                                draft = draft.withDiscoveredModels(found)
                                status = "已获取 ${found.size} 个模型"
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { status = e.message ?: "获取模型失败" }
                            finally { fetching = false }
                        }
                    }) { Text(if (fetching) "正在获取…" else "获取／刷新模型") }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
                item {
                    OutlinedTextField(manual, { manual = it }, singleLine = true,
                        label = { Text("手动添加模型 ID") })
                    TextButton(enabled = manual.isNotBlank(), onClick = {
                        val id = manual.trim()
                        draft = draft.copy(models = (draft.models + id).distinct(),
                            availableModels = (draft.availableModels + id).distinct())
                        manual = ""
                    }) { Text("添加并勾选") }
                    Text("启用的模型（已选 ${draft.models.size}）", style = MaterialTheme.typography.titleSmall)
                }
                items(draft.availableModels, key = { it }) { id ->
                    val checked = id in draft.models
                    FilterChip(selected = checked, modifier = Modifier.fillMaxWidth(),
                        onClick = { draft = draft.copy(models = if (checked) draft.models - id else draft.models + id) },
                        leadingIcon = if (checked) ({ Text("✓") }) else null, label = { Text(id) })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ready && !fetching, onClick = {
                try {
                    save(draft.copy(name = draft.name.trim().ifBlank { "自定义服务商" },
                        baseUrl = draft.baseUrl.trim(), apiKey = draft.apiKey.trim()))
                } catch (e: Exception) { status = e.message ?: "保存失败" }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } })
}
