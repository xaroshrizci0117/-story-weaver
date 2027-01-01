package com.storyweaver.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.AppearanceSettings
import com.storyweaver.app.data.World
import com.storyweaver.app.data.WorldPlayer
import com.storyweaver.app.data.ModelProvider
import com.storyweaver.app.data.ProactiveSettings
import com.storyweaver.app.data.ReadingSettings
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.TaskRoute
import com.storyweaver.app.data.TaskType
import com.storyweaver.app.network.WeaverApi
import com.storyweaver.app.world.copyImageToAppStorage
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private enum class ProfilePage {
    MENU, PROVIDERS, ROUTING, APPEARANCE, NOTIFICATIONS, USAGE, ABOUT
}

@Composable
fun ProfileScreen(
    world: World?,
    player: WorldPlayer,
    onPlayerProfile: () -> Unit,
    store: Store,
    config: AppConfig,
    providers: List<ModelProvider>,
    taskRoutes: Map<TaskType, TaskRoute>,
    reading: ReadingSettings,
    appearance: AppearanceSettings,
    proactive: ProactiveSettings,
    onProvidersChanged: (List<ModelProvider>) -> Unit,
    onRoutesChanged: (Map<TaskType, TaskRoute>) -> Unit,
    onReadingChanged: (ReadingSettings) -> Unit,
    onAppearanceChanged: (AppearanceSettings) -> Unit,
    onProactiveChanged: (ProactiveSettings) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(ProfilePage.MENU) }
    var status by remember { mutableStateOf("") }

    val globalBgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val path = copyImageToAppStorage(context, uri, "backgrounds", "global_bg")
                    val next = appearance.copy(globalBgPath = path)
                    config.saveAppearance(next)
                    onAppearanceChanged(next)
                    status = "全局背景已更新"
                } catch (e: Exception) {
                    status = e.message ?: "背景保存失败"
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
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (page != ProfilePage.MENU) {
                IconButton(onClick = { page = ProfilePage.MENU; status = "" }) {
                    Icon(WeaverIcons.Back, contentDescription = "返回")
                }
            }
            Text(
                when (page) {
                    ProfilePage.MENU -> "我"
                    ProfilePage.PROVIDERS -> "多服务商管理"
                    ProfilePage.ROUTING -> "按任务分配模型"
                    ProfilePage.APPEARANCE -> "外观与阅读"
                    ProfilePage.NOTIFICATIONS -> "消息通知"
                    ProfilePage.USAGE -> "用量统计"
                    ProfilePage.ABOUT -> "关于织界"
                },
                style = MaterialTheme.typography.headlineMedium
            )
        }

        when (page) {
            ProfilePage.MENU -> {
                val defaultRoute = taskRoutes[TaskType.DEFAULT]
                val defaultProvider = providers.firstOrNull { it.id == defaultRoute?.providerId && defaultRoute?.model in it.models && it.enabled }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (world != null) {
                        Card(onClick = onPlayerProfile, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AvatarImage(player.nickname, player.avatarPath, 50.dp)
                                Column {
                                    Text(player.nickname, style = MaterialTheme.typography.titleMedium)
                                    Text("${world.name} · 玩家主页", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    } else {
                        Text("选择世界后即可设置玩家头像和昵称。", style = MaterialTheme.typography.bodySmall)
                    }
                    MenuGroupCard(
                        title = "模型与服务",
                        items = listOf(
                            Triple("多服务商管理", "已配置 ${providers.size} 个服务商（Key 本地加密）") { page = ProfilePage.PROVIDERS },
                            Triple("按任务分配模型", defaultProvider?.let { "${it.name} · ${defaultRoute?.model.orEmpty()}" } ?: "尚未绑定默认模型") { page = ProfilePage.ROUTING },
                            Triple("用量统计", "查看请求次数、Token 与耗时") { page = ProfilePage.USAGE }
                        )
                    )
                    MenuGroupCard(
                        title = "阅读与个性化",
                        items = listOf(
                            Triple("外观与阅读", "三套主题 · ${reading.fontSize}sp · 背景透明度 ${(appearance.bgAlpha * 100).toInt()}%") { page = ProfilePage.APPEARANCE },
                            Triple("消息通知", if (proactive.enabled) "已开启 NPC 主动消息" else "已关闭 NPC 主动消息") { page = ProfilePage.NOTIFICATIONS }
                        )
                    )
                    MenuGroupCard(
                        title = "系统",
                        items = listOf(
                            Triple("关于织界", "V1.0-dev · 原生 Kotlin + Compose") { page = ProfilePage.ABOUT }
                        )
                    )
                    Spacer(Modifier.height(72.dp))
                }
            }

            ProfilePage.PROVIDERS -> {
                var editing by remember { mutableStateOf<ModelProvider?>(null) }
                var busy by remember { mutableStateOf(false) }

                Button(
                    onClick = {
                        editing = ModelProvider(
                            id = config.newProviderId(),
                            name = "",
                            baseUrl = "https://api.openai.com/v1",
                            apiKey = ""
                        )
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(WeaverIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加服务商")
                }

                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (providers.isEmpty()) {
                        item {
                            Text(
                                "尚未添加任何服务商。支持 OpenAI、DeepSeek、Gemini、Claude 等兼容 /v1 接口。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(providers, key = { it.id }) { p ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                        Text(
                                            p.baseUrl,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "已选模型：${p.models.size}/${p.availableModels.size} · Key：${if (p.apiKey.isNotBlank()) "已加密保存" else "未填写"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = p.enabled,
                                        onCheckedChange = { enabled ->
                                            val updated = providers.map { if (it.id == p.id) it.copy(enabled = enabled) else it }
                                            config.saveProviders(updated)
                                            onProvidersChanged(updated)
                                        }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { editing = p }) { Text("编辑") }
                                    TextButton(enabled = !busy && p.models.isNotEmpty(), onClick = {
                                        busy = true
                                        status = "正在测试 ${p.name} 连接…"
                                        scope.launch {
                                            try {
                                                val ping = JSONArray().put(JSONObject().put("role", "user").put("content", "回复OK"))
                                                val res = WeaverApi(p).chat(p.models.first(), ping, temperature = 0.0)
                                                status = "${p.name} 连接成功（${res.usage.durationMs}ms）"
                                            } catch (e: Exception) {
                                                status = e.message ?: "测试失败"
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }) { Text("测试连接") }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = {
                                        val updated = providers.filterNot { it.id == p.id }
                                        config.saveProviders(updated)
                                        onProvidersChanged(updated)
                                    }) {
                                        Icon(WeaverIcons.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }

                editing?.let { draft ->
                    ProviderEditor(draft, isNew = providers.none { it.id == draft.id }, onClose = { editing = null }) { item ->
                        val updated = if (providers.any { it.id == item.id })
                            providers.map { if (it.id == item.id) item else it } else providers + item
                        config.saveProviders(updated)
                        onProvidersChanged(updated)
                        editing = null
                        status = "已保存服务商「${item.name}」"
                    }
                }
            }

            ProfilePage.ROUTING -> {
                var pickingFor by remember { mutableStateOf<TaskType?>(null) }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(TaskType.entries) { task ->
                        val route = taskRoutes[task] ?: TaskRoute()
                        val prov = providers.firstOrNull { it.id == route.providerId }
                        Card(
                            onClick = { pickingFor = task },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(task.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                Text(task.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    if (prov != null && prov.enabled && route.model in prov.models) "${prov.name} / ${route.model}" else "未单独指定（跟随默认）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }

                pickingFor?.let { task ->
                    AlertDialog(
                        onDismissRequest = { pickingFor = null },
                        title = { Text("为「${task.label}」选择模型") },
                        text = {
                            Column(
                                modifier = Modifier
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (task != TaskType.DEFAULT) {
                                    TextButton(onClick = {
                                        val next = taskRoutes.toMutableMap().apply { put(task, TaskRoute()) }
                                        config.saveTaskRoutes(next)
                                        onRoutesChanged(next)
                                        pickingFor = null
                                    }) { Text("清空（跟随全局默认）") }
                                }
                                if (providers.isEmpty()) {
                                    Text("请先在「多服务商管理」中添加服务商。", style = MaterialTheme.typography.bodySmall)
                                }
                                providers.filter { it.enabled }.forEach { p ->
                                    Text(p.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    if (p.models.isEmpty()) {
                                        Text("（请先在服务商编辑页勾选模型）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        p.models.forEach { m ->
                                            TextButton(onClick = {
                                                val next = taskRoutes.toMutableMap().apply { put(task, TaskRoute(p.id, m)) }
                                                config.saveTaskRoutes(next)
                                                onRoutesChanged(next)
                                                pickingFor = null
                                            }) { Text(m) }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { pickingFor = null }) { Text("关闭") }
                        }
                    )
                }
            }

            ProfilePage.APPEARANCE -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("主视觉主题", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("苹果极简", "轻小说", "沉浸电影").forEachIndexed { idx, label ->
                            val selected = appearance.themeId == idx
                            if (selected) {
                                Button(onClick = {}) { Text(label) }
                            } else {
                                OutlinedButton(onClick = {
                                    val next = appearance.copy(themeId = idx)
                                    config.saveAppearance(next)
                                    onAppearanceChanged(next)
                                }) { Text(label) }
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("对话背景", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { globalBgPicker.launch(arrayOf("image/*")) }) {
                            Text("选择全局背景图")
                        }
                        if (appearance.globalBgPath.isNotBlank()) {
                            TextButton(onClick = {
                                val next = appearance.copy(globalBgPath = "")
                                config.saveAppearance(next)
                                onAppearanceChanged(next)
                            }) { Text("清除") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("随剧情自动切换世界包背景", modifier = Modifier.weight(1f))
                        Switch(checked = appearance.autoStoryBackground, onCheckedChange = { enabled ->
                            val next = appearance.copy(autoStoryBackground = enabled)
                            config.saveAppearance(next)
                            onAppearanceChanged(next)
                        })
                    }
                    val setBgAlpha: (Float) -> Unit = { raw ->
                        val next = appearance.copy(bgAlpha = raw.coerceIn(0f, 1f))
                        config.saveAppearance(next)
                        onAppearanceChanged(next)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "背景透明度 ${(appearance.bgAlpha * 100).toInt()}%",
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = appearance.bgAlpha > 0.005f,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                            onClick = { setBgAlpha(appearance.bgAlpha - 0.05f) }
                        ) { Text("-5%") }
                        OutlinedButton(
                            enabled = appearance.bgAlpha < 0.995f,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                            onClick = { setBgAlpha(appearance.bgAlpha + 0.05f) }
                        ) { Text("+5%") }
                    }
                    Slider(
                        value = appearance.bgAlpha,
                        onValueChange = { setBgAlpha(it) },
                        valueRange = 0f..1f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0f to "0%", 0.2f to "20%", 0.5f to "50%", 0.8f to "80%", 1f to "100%").forEach { (v, label) ->
                            val selected = kotlin.math.abs(appearance.bgAlpha - v) < 0.025f
                            if (selected) {
                                Button(
                                    onClick = {},
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) { Text(label, style = MaterialTheme.typography.labelMedium) }
                            } else {
                                OutlinedButton(
                                    onClick = { setBgAlpha(v) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) { Text(label, style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                    val setBubbleAlpha: (Float) -> Unit = { raw ->
                        val next = appearance.copy(bubbleAlpha = raw.coerceIn(0.35f, 1f))
                        config.saveAppearance(next)
                        onAppearanceChanged(next)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "气泡透明度 ${(appearance.bubbleAlpha * 100).toInt()}%（有背景图时生效）",
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            enabled = appearance.bubbleAlpha > 0.355f,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                            onClick = { setBubbleAlpha(appearance.bubbleAlpha - 0.05f) }
                        ) { Text("-5%") }
                        OutlinedButton(
                            enabled = appearance.bubbleAlpha < 0.995f,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                            onClick = { setBubbleAlpha(appearance.bubbleAlpha + 0.05f) }
                        ) { Text("+5%") }
                    }
                    Slider(
                        value = appearance.bubbleAlpha,
                        onValueChange = { setBubbleAlpha(it) },
                        valueRange = 0.35f..1f
                    )
                    Text("背景模糊度 ${appearance.bgBlur.toInt()} dp（推荐 0 dp 保持清晰）")
                    Slider(
                        value = appearance.bgBlur,
                        onValueChange = {
                            val next = appearance.copy(bgBlur = it)
                            config.saveAppearance(next)
                            onAppearanceChanged(next)
                        },
                        valueRange = 0f..24f
                    )

                    HorizontalDivider()
                    Text("阅读排版", style = MaterialTheme.typography.titleMedium)
                    Text("字号 ${reading.fontSize} sp")
                    Slider(
                        value = reading.fontSize.toFloat(),
                        onValueChange = { onReadingChanged(reading.copy(fontSize = it.toInt())) },
                        onValueChangeFinished = { config.saveReading(reading) },
                        valueRange = 14f..24f,
                        steps = 9
                    )
                    Text("行距 ${reading.lineHeight} sp")
                    Slider(
                        value = reading.lineHeight.toFloat(),
                        onValueChange = { onReadingChanged(reading.copy(lineHeight = it.toInt())) },
                        onValueChangeFinished = { config.saveReading(reading) },
                        valueRange = 24f..42f,
                        steps = 17
                    )
                    Text("字间距 ${"%.1f".format(reading.letterSpacing)} sp")
                    Slider(
                        value = reading.letterSpacing,
                        onValueChange = { onReadingChanged(reading.copy(letterSpacing = it)) },
                        onValueChangeFinished = { config.saveReading(reading) },
                        valueRange = 0f..2f
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("显示括号内心理描写", modifier = Modifier.weight(1f))
                        Switch(
                            checked = reading.showInnerThought,
                            onCheckedChange = {
                                val next = reading.copy(showInnerThought = it)
                                config.saveReading(next)
                                onReadingChanged(next)
                            }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("活世界与群像呼吸生态协议")
                            Text(
                                "全局常驻 · 真实时空流动、独立NPC生态与张力调度",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = reading.livingWorldProtocol,
                            onCheckedChange = {
                                val next = reading.copy(livingWorldProtocol = it)
                                config.saveReading(next)
                                onReadingChanged(next)
                            }
                        )
                    }
                    Text("回复篇幅", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("short" to "精简", "medium" to "适中", "long" to "详尽").forEach { (k, label) ->
                            val sel = reading.responseLength == k
                            if (sel) Button(onClick = {}) { Text(label) }
                            else OutlinedButton(onClick = {
                                val next = reading.copy(responseLength = k)
                                config.saveReading(next)
                                onReadingChanged(next)
                            }) { Text(label) }
                        }
                    }
                    Text("叙事风格", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("auto" to "自动贴合原著", "light" to "日系轻小说", "formal" to "正式小说").forEach { (k, label) ->
                            val sel = reading.narrativeStyle == k
                            if (sel) Button(onClick = {}) { Text(label) }
                            else OutlinedButton(onClick = {
                                val next = reading.copy(narrativeStyle = k)
                                config.saveReading(next)
                                onReadingChanged(next)
                            }) { Text(label) }
                        }
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Text(
                            "预览：她轻轻推开窗，「今晚的风有点凉。」",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    Spacer(Modifier.height(72.dp))
                }
            }

            ProfilePage.NOTIFICATIONS -> {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("启用 NPC 主动消息（仅游玩期间触发）", modifier = Modifier.weight(1f))
                        Switch(
                            checked = proactive.enabled,
                            onCheckedChange = {
                                val next = proactive.copy(enabled = it)
                                config.saveProactive(next)
                                onProactiveChanged(next)
                            }
                        )
                    }
                    Text("冷却回合数：每至少 ${proactive.minTurnsCooldown} 轮剧情后可触发一次")
                    Slider(
                        value = proactive.minTurnsCooldown.toFloat(),
                        onValueChange = { onProactiveChanged(proactive.copy(minTurnsCooldown = it.toInt())) },
                        onValueChangeFinished = { config.saveProactive(proactive) },
                        valueRange = 1f..10f,
                        steps = 8
                    )
                    Text("触发概率：${proactive.triggerChancePercent}%")
                    Slider(
                        value = proactive.triggerChancePercent.toFloat(),
                        onValueChange = { onProactiveChanged(proactive.copy(triggerChancePercent = it.toInt())) },
                        onValueChangeFinished = { config.saveProactive(proactive) },
                        valueRange = 5f..100f
                    )
                    Text(
                        "为控制 API 费用，织界不会在后台常驻轮询发消息；主动消息仅在你推进主线剧情或导演控制台测试时按概率触发。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ProfilePage.USAGE -> {
                val records by store.observeUsageRecords().collectAsState(initial = emptyList())
                val totalCalls = records.size
                val failedCalls = records.count { !it.success }
                val totalPrompt = records.sumOf { it.promptTokens }
                val totalCompletion = records.sumOf { it.completionTokens }
                val avgMs = if (records.isEmpty()) 0L else records.map { it.durationMs }.average().toLong()

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("总请求：$totalCalls 次（失败 $failedCalls 次）", style = MaterialTheme.typography.titleMedium)
                        Text("输入 Token：$totalPrompt · 输出 Token：$totalCompletion", style = MaterialTheme.typography.bodyMedium)
                        Text("平均耗时：${avgMs} ms", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { scope.launch { store.clearUsageRecords() } }) {
                            Text("清空统计记录")
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(records, key = { it.id }) { r ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "[${r.task}] ${r.providerName} · ${r.model}",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    if (r.success) "成功 · ${r.promptTokens}+${r.completionTokens} tok · ${r.durationMs}ms" else "失败 · ${r.error}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (r.success) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }

            ProfilePage.ABOUT -> {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("织界 Story Weaver", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("版本：V1.0-dev（重构版 Batch 1）", style = MaterialTheme.typography.bodyMedium)
                        Text("架构：Kotlin + Jetpack Compose + Room V3 + OkHttp SSE + Android Keystore", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("特性：多服务商按任务路由、分支隔离私聊、NPC 主动消息、三套视觉主题、导演控制台、一键重新生成。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuGroupCard(
    title: String,
    items: List<Triple<String, String, () -> Unit>>
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column {
                items.forEachIndexed { idx, (label, sub, onClick) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClick)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (idx != items.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}
