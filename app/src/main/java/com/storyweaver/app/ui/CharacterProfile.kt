package com.storyweaver.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.Character
import com.storyweaver.app.data.StateSnapshot
import com.storyweaver.app.data.Store
import com.storyweaver.app.world.copyImageToAppStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

@Composable
internal fun resolvedAvatar(config: AppConfig, character: Character): String {
    val revision by config.avatarRevision.collectAsState()
    return remember(character, revision) {
        config.resolveAvatarPath(character.worldId, character.id, character.name)
    }
}

@Composable
internal fun CharacterProfile(
    character: Character,
    nodeId: String?,
    snapshot: StateSnapshot?,
    store: Store,
    config: AppConfig,
    onDismiss: () -> Unit,
    onChat: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val world = character.worldId
    val relation = remember(snapshot, character, nodeId) {
        val npcs = snapshot?.takeIf { it.turnId == nodeId }?.let { runCatching { JSONObject(it.npcJson) }.getOrNull() }
        npcs?.optJSONObject(character.id) ?: npcs?.optJSONObject(character.name)
    }
    val friend = relation?.optBoolean("friend") == true
    val avatar = resolvedAvatar(config, character)
    var muted by remember(character) { mutableStateOf(config.isCharacterMuted(world, character.id)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun update(action: suspend () -> Unit) {
        busy = true
        error = ""
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "未能保存修改"
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) update {
            if (character.id.startsWith("dyn_")) store.ensureCharacter(character)
            val saved = copyImageToAppStorage(context, uri, "avatars", UUID.randomUUID().toString())
            config.saveGlobalAvatarPath(character, saved)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("角色主页") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CharacterAvatar(character, overridePath = avatar, size = 72.dp)
                    Text(character.name, style = MaterialTheme.typography.titleLarge)
                }
                Row {
                    TextButton(enabled = !busy, onClick = { picker.launch("image/*") }) { Text("更换头像（全局）") }
                    if (avatar.isNotBlank()) TextButton(enabled = !busy, onClick = {
                        update {
                            if (character.id.startsWith("dyn_")) store.ensureCharacter(character)
                            config.saveGlobalAvatarPath(character, "")
                        }
                    }) { Text("恢复默认") }
                }
                Text("当前动态状态", style = MaterialTheme.typography.titleSmall)
                val fields = relation?.keys()?.asSequence()?.filter { it != "friend" }?.toList().orEmpty()
                if (fields.isEmpty()) Text("暂无动态状态记录", style = MaterialTheme.typography.bodySmall)
                fields.forEach { Text("$it：${relation?.opt(it)}", style = MaterialTheme.typography.bodySmall) }
                Text("设定简介", style = MaterialTheme.typography.titleSmall)
                Text(character.persona.ifBlank { "暂无设定简介" }, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("屏蔽该角色主动消息", modifier = Modifier.weight(1f))
                    Switch(checked = muted, onCheckedChange = {
                        config.setCharacterMuted(world, character.id, it)
                        muted = it
                    })
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Button(enabled = !busy && nodeId != null, onClick = {
                    if (friend) onChat(character.id)
                    else if (nodeId != null) update { store.befriend(world, nodeId, character) }
                }) { Text(if (friend) "前往独立私聊" else "加为好友（当前分支）") }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") } }
    )
}
