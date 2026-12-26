package com.storyweaver.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.Character
import com.storyweaver.app.data.FriendMessage
import com.storyweaver.app.data.ResolvedEndpoint
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.TaskType
import com.storyweaver.app.data.Turn
import com.storyweaver.app.data.World
import com.storyweaver.app.data.branchPath
import com.storyweaver.app.data.filterMessagesForBranch
import com.storyweaver.app.network.UsageMetrics
import com.storyweaver.app.network.WeaverApi
import com.storyweaver.app.network.recordUsage
import com.storyweaver.app.world.copyImageToAppStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

/**
 * Triggers an in-play proactive message from an eligible friend NPC.
 * Never runs in background; called cleanly after story turns or explicit user action.
 */
suspend fun maybeTriggerProactiveMessage(
    world: World,
    nodeId: String?,
    lineage: List<Turn>,
    cast: List<Character>,
    npcJson: String,
    allFriendMessages: List<FriendMessage>,
    endpoint: ResolvedEndpoint?,
    config: AppConfig,
    store: Store,
    force: Boolean = false
): Pair<Character, FriendMessage>? {
    if (endpoint == null || nodeId == null || cast.isEmpty()) return null
    val settings = config.loadProactive()
    if (!force && !settings.enabled) return null

    val npcObj = runCatching { JSONObject(npcJson) }.getOrNull() ?: return null
    val friends = cast.filter { c ->
        val node = npcObj.optJSONObject(c.id) ?: npcObj.optJSONObject(c.name)
        node?.optBoolean("friend", false) == true && !config.isCharacterMuted(world.id, c.id)
    }
    if (friends.isEmpty()) return null

    val lineageIds = lineage.map { it.id }.toSet()
    val branchMsgs = filterMessagesForBranch(allFriendMessages, lineageIds)

    if (!force) {
        if (lineage.size < settings.minTurnsCooldown) return null
        val lastProactiveNode = branchMsgs.lastOrNull { it.isProactive }?.nodeId
        if (lastProactiveNode != null) {
            val lastIdx = lineage.indexOfFirst { it.id == lastProactiveNode }
            if (lastIdx >= 0 && (lineage.size - 1 - lastIdx) < settings.minTurnsCooldown) return null
        }
        if (Random.nextInt(100) >= settings.triggerChancePercent) return null
    }

    val chosen = friends.random()
    val relation = npcObj.optJSONObject(chosen.id) ?: npcObj.optJSONObject(chosen.name) ?: JSONObject()
    val recentStory = lineage.takeLast(4).joinToString("\n") { turn ->
        val p = if (turn.player.isNotBlank()) "玩家：${turn.player}\n" else ""
        "${p}剧情：${turn.reply.take(260)}"
    }

    val systemPrompt = buildString {
        appendLine("你是${chosen.name}。你与玩家互为好友，现在你准备主动给玩家发一条简短的私信（1到2句话）。")
        appendLine("你可以根据近期剧情和当前关系进行问候、关心、分享线索、吐槽或发出邀请。")
        appendLine("严格遵守：不替玩家行动，不泄露你不可能知道的秘密或未来剧情，只输出私信正文，不要加引号或姓名。")
        if (chosen.persona.isNotBlank()) {
            appendLine("人物设定：${chosen.persona.take(600)}")
        }
        appendLine("当前关系状态：$relation")
    }

    val messages = JSONArray()
        .put(JSONObject().put("role", "system").put("content", systemPrompt))
        .put(JSONObject().put("role", "user").put("content", "近期剧情：\n$recentStory\n请发出一条符合你性格的主动私信。"))

    return try {
        val result = WeaverApi(endpoint.provider).chat(endpoint.model, messages, temperature = 0.9)
        recordUsage(store, endpoint, TaskType.FRIEND, result.usage, true)
        val content = result.content.trim().trim('“', '”', '「', '」', '"')
        if (content.isBlank()) return null
        // Guard: ensure timeline didn't switch while awaiting response
        if (store.head(world.id)?.turnId != nodeId) return null
        val msg = FriendMessage(
            id = UUID.randomUUID().toString(),
            worldId = world.id,
            nodeId = nodeId,
            characterId = chosen.id,
            role = "assistant",
            content = content,
            isProactive = true,
            isRead = false,
            created = System.currentTimeMillis()
        )
        store.addFriendMessage(msg)
        chosen to msg
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recordUsage(store, endpoint, TaskType.FRIEND, UsageMetrics(), false, e.message ?: "主动消息失败")
        null
    }
}

@Composable
fun FriendsScreen(
    world: World?,
    store: Store,
    config: AppConfig,
    palette: WeaverPalette,
    friendEndpoint: ResolvedEndpoint?,
    initialCharacterId: String? = null,
    onConsumeInitialCharacter: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (world == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                "请先在「世界」中选择或导入一个世界",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val head by remember(world.id) { store.observeHead(world.id) }.collectAsState(initial = null)
    val turns by remember(world.id) { store.turns(world.id) }.collectAsState(initial = emptyList())
    val cast by remember(world.id) { store.characters(world.id) }.collectAsState(initial = emptyList())
    val allMessages by remember(world.id) { store.observeFriendMessages(world.id) }.collectAsState(initial = emptyList())

    val path = remember(turns, head?.turnId) { branchPath(turns, head?.turnId, { it.id }, { it.parent }) }
    val lineageIds = remember(path) { path.map { it.id }.toSet() }
    val branchMessages = remember(allMessages, lineageIds) { filterMessagesForBranch(allMessages, lineageIds) }
    val node = head?.turnId

    var npcState by remember(world.id, node) { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(world.id, node) {
        npcState = node?.let { store.snapshot(world.id, it) }?.let {
            runCatching { JSONObject(it.npcJson) }.getOrNull()
        }
    }

    val friends = remember(cast, npcState) {
        cast.filter { c ->
            val obj = npcState?.optJSONObject(c.id) ?: npcState?.optJSONObject(c.name)
            obj?.optBoolean("friend", false) == true
        }
    }

    var selected by remember(world.id) { mutableStateOf<Character?>(null) }
    var showProfileCard by remember { mutableStateOf<Character?>(null) }
    var avatarTarget by remember { mutableStateOf<Character?>(null) }
    var avatarVersion by remember { mutableIntStateOf(0) }
    var draft by remember(world.id, node) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(initialCharacterId, cast) {
        if (!initialCharacterId.isNullOrBlank()) {
            cast.firstOrNull { it.id == initialCharacterId }?.let {
                selected = it
                onConsumeInitialCharacter()
            }
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = avatarTarget
        if (uri != null && target != null) {
            scope.launch {
                try {
                    val saved = copyImageToAppStorage(context, uri, "avatars", "${world.id}_${target.id}")
                    config.saveCustomAvatarPath(world.id, target.id, saved)
                    avatarVersion++
                } catch (e: Exception) {
                    error = e.message ?: "头像更新失败"
                }
            }
        }
    }

    val activeChar = selected
    if (activeChar == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("好友", style = MaterialTheme.typography.headlineMedium)

            if (friends.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("暂无好友", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "好友列表不会默认包含原著全部人物。请在主线剧情中与角色结识并交换联系方式，或在「导演控制台」中手动添加好友。",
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
                    items(friends, key = { it.id }) { c ->
                        val charMsgs = branchMessages.filter { it.characterId == c.id }
                        val unread = charMsgs.count { it.role == "assistant" && !it.isRead }
                        val lastMsg = charMsgs.lastOrNull()
                        val customAvatar = remember(avatarVersion, c.id) { config.customAvatarPath(world.id, c.id) }

                        Card(
                            onClick = { selected = c },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CharacterAvatar(c, overridePath = customAvatar, size = 46.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = lastMsg?.content ?: "点击开始独立私聊",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (unread > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFE5484D)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (unread > 99) "99" else unread.toString(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                IconButton(onClick = { showProfileCard = c }) {
                                    Icon(WeaverIcons.Profile, contentDescription = "角色卡", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    } else {
        val chatMessages = remember(branchMessages, activeChar.id) {
            branchMessages.filter { it.characterId == activeChar.id }
        }
        val listState = rememberLazyListState()
        val customAvatar = remember(avatarVersion, activeChar.id) { config.customAvatarPath(world.id, activeChar.id) }

        LaunchedEffect(activeChar.id, chatMessages.size) {
            store.markFriendRead(world.id, activeChar.id)
            if (chatMessages.isNotEmpty()) {
                listState.scrollToItem(chatMessages.lastIndex)
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(enabled = !busy, onClick = { selected = null }) {
                        Icon(WeaverIcons.Back, contentDescription = "返回")
                    }
                    CharacterAvatar(activeChar, overridePath = customAvatar, size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(activeChar.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "分支隔离私聊",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showProfileCard = activeChar }) {
                        Icon(WeaverIcons.Profile, contentDescription = "角色卡", modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Messages
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (chatMessages.isEmpty()) {
                    item {
                        Text(
                            "还没有私聊记录。发出第一句话，或等 TA 在剧情中主动联系你。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
                items(chatMessages, key = { it.id }) { m ->
                    val isUser = m.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                        verticalAlignment = Alignment.Top
                    ) {
                        if (!isUser) {
                            CharacterAvatar(activeChar, overridePath = customAvatar, size = 30.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isUser) palette.userBubbleBg else palette.bubbleBg,
                            shadowElevation = 0.5.dp,
                            modifier = Modifier.widthIn(max = 280.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                if (m.isProactive) {
                                    Text(
                                        "主动消息",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = m.content,
                                    color = if (isUser) palette.userBubbleText else palette.dialogueColor,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }

            if (error.isNotBlank()) {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // Input bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("给 ${activeChar.name} 发私信…") },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !busy && draft.isNotBlank() && friendEndpoint != null,
                        shape = CircleShape,
                        onClick = {
                            val ep = friendEndpoint ?: return@Button
                            val sent = draft.trim()
                            busy = true
                            error = ""
                            scope.launch {
                                try {
                                    val relation = npcState?.optJSONObject(activeChar.id)
                                        ?: npcState?.optJSONObject(activeChar.name)
                                    val recent = path.takeLast(6).joinToString("\n") { turn ->
                                        "玩家：${turn.player}\n剧情：${turn.reply.take(400)}"
                                    }
                                    val systemPrompt = buildString {
                                        appendLine("你是${activeChar.name}。以角色身份与玩家私聊，不替玩家行动。")
                                        appendLine("仅依据已知剧情与当前关系，不泄露未来或你未知的秘密。")
                                        if (activeChar.persona.isNotBlank()) {
                                            appendLine("角色设定：\n${activeChar.persona}")
                                        }
                                        if (relation != null) {
                                            appendLine("当前关系状态：$relation")
                                        }
                                        if (recent.isNotBlank()) {
                                            appendLine("近期剧情：\n$recent")
                                        }
                                    }
                                    val req = JSONArray()
                                        .put(JSONObject().put("role", "system").put("content", systemPrompt))
                                    chatMessages.takeLast(20).forEach { m ->
                                        req.put(JSONObject().put("role", m.role).put("content", m.content))
                                    }
                                    req.put(JSONObject().put("role", "user").put("content", sent))

                                    val result = WeaverApi(ep.provider).chat(ep.model, req)
                                    recordUsage(store, ep, TaskType.FRIEND, result.usage, true)
                                    check(store.head(world.id)?.turnId == node) { "时间线已改变，私信未写入当前分支" }

                                    val now = System.currentTimeMillis()
                                    store.addFriendMessage(
                                        FriendMessage(
                                            id = UUID.randomUUID().toString(),
                                            worldId = world.id,
                                            nodeId = node,
                                            characterId = activeChar.id,
                                            role = "user",
                                            content = sent,
                                            isProactive = false,
                                            isRead = true,
                                            created = now
                                        )
                                    )
                                    store.addFriendMessage(
                                        FriendMessage(
                                            id = UUID.randomUUID().toString(),
                                            worldId = world.id,
                                            nodeId = node,
                                            characterId = activeChar.id,
                                            role = "assistant",
                                            content = result.content.trim(),
                                            isProactive = false,
                                            isRead = true,
                                            created = now + 1
                                        )
                                    )
                                    if (draft.trim() == sent) draft = ""
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    recordUsage(store, ep, TaskType.FRIEND, UsageMetrics(), false, e.message ?: "私聊失败")
                                    error = e.message ?: "私聊失败"
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    ) {
                        Icon(WeaverIcons.Send, contentDescription = "发送", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    // 角色卡弹窗
    showProfileCard?.let { c ->
        val obj = npcState?.optJSONObject(c.id) ?: npcState?.optJSONObject(c.name)
        val customAvatar = remember(avatarVersion, c.id) { config.customAvatarPath(world.id, c.id) }
        var muted by remember(c.id) { mutableStateOf(config.isCharacterMuted(world.id, c.id)) }

        AlertDialog(
            onDismissRequest = { showProfileCard = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CharacterAvatar(c, overridePath = customAvatar, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(c.name)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (obj != null) {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (k == "friend") continue
                            Text(
                                "$k：${obj.opt(k)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        Text("暂无动态状态记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (c.persona.isNotBlank()) {
                        Text(
                            "设定摘要：${c.persona.take(180)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("屏蔽该角色主动消息", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = muted, onCheckedChange = {
                            muted = it
                            config.setCharacterMuted(world.id, c.id, it)
                        })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            avatarTarget = c
                            avatarPicker.launch(arrayOf("image/*"))
                        }) { Text("更换头像") }
                        if (customAvatar.isNotBlank()) {
                            TextButton(onClick = {
                                config.saveCustomAvatarPath(world.id, c.id, "")
                                avatarVersion++
                            }) { Text("恢复默认") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileCard = null }) { Text("关闭") }
            }
        )
    }
}
