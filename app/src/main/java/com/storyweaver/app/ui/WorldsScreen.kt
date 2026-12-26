package com.storyweaver.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.World
import com.storyweaver.app.world.copyImageToAppStorage
import com.storyweaver.app.world.importSuzuPackage
import com.storyweaver.app.world.loadBackgroundIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun WorldsScreen(
    worlds: List<World>,
    activeWorld: World?,
    store: Store,
    config: AppConfig,
    onSelectWorld: (World, Boolean) -> Unit,
    onWorldDeleted: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var setting by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<World?>(null) }
    var bgTargetWorldId by remember { mutableStateOf<String?>(null) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "正在导入世界包…"
                try {
                    val w = importSuzuPackage(context, uri, store)
                    status = "已导入「${w.name}」"
                    onSelectWorld(w, true)
                } catch (e: Exception) {
                    status = e.message ?: "导入失败"
                } finally {
                    busy = false
                }
            }
        }
    }

    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val wid = bgTargetWorldId
        if (uri != null && wid != null) {
            scope.launch {
                try {
                    val path = copyImageToAppStorage(context, uri, "backgrounds", "world_$wid")
                    config.saveWorldBgPath(wid, path)
                    status = "已更新世界背景"
                } catch (e: Exception) {
                    status = e.message ?: "背景设置失败"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "世界",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                enabled = !busy,
                onClick = { showCreate = true },
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(WeaverIcons.Plus, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新建")
            }
        }

        Button(
            enabled = !busy,
            onClick = { importer.launch(arrayOf("*/*")) },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(WeaverIcons.Book, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "正在导入…" else "导入 Suzu v3 世界包 (.suzu-world / .zip)")
        }

        if (status.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    status,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (worlds.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("还没有世界", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "你可以导入现成的 Suzu v3 世界包，或者点击右上角「新建」手动创建一个原创世界。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(worlds, key = { it.id }) { w ->
                    val isSelected = activeWorld?.id == w.id
                    val backgroundCount by produceState<Int?>(null, w.id) {
                        value = withContext(Dispatchers.IO) { loadBackgroundIndex(context, w.id).images.size }
                    }
                    Card(
                        onClick = { onSelectWorld(w, true) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 3.dp else 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    w.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            "当前",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            backgroundCount?.let { Text("已识别 ${it} 张场景背景", style = MaterialTheme.typography.bodySmall) }
                            if (w.setting.isNotBlank()) {
                                Text(
                                    w.setting.replace("\n", " ").take(68),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    bgTargetWorldId = w.id
                                    bgPicker.launch(arrayOf("image/*"))
                                }) {
                                    Text("设置背景")
                                }
                                IconButton(onClick = { deleteTarget = w }) {
                                    Icon(
                                        WeaverIcons.Delete,
                                        contentDescription = "删除世界",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("新建原创世界") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("世界名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = setting,
                        onValueChange = { setting = it },
                        label = { Text("世界观设定（可选）") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val w = World(UUID.randomUUID().toString(), name.trim(), setting.trim())
                        scope.launch {
                            store.addWorld(w)
                            name = ""
                            setting = ""
                            showCreate = false
                            onSelectWorld(w, true)
                        }
                    }
                ) { Text("创建并进入") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("取消") }
            }
        )
    }

    deleteTarget?.let { w ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除世界「${w.name}」？") },
            text = { Text("将同时清空该世界的剧情分支、快照、角色和私聊记录，操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        store.deleteWorldCascade(w.id)
                        onWorldDeleted(w.id)
                        deleteTarget = null
                    }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}
