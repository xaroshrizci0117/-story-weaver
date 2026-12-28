package com.storyweaver.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.World
import com.storyweaver.app.data.WorldPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun PlayerMessage(player: WorldPlayer, message: String, palette: WeaverPalette,
    onProfile: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(player.nickname, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable(onClick = onProfile).padding(bottom = 3.dp))
            Surface(shape = RoundedCornerShape(18.dp), color = palette.userBubbleBg,
                modifier = Modifier.widthIn(max = 290.dp)) {
                Text(message, color = palette.userBubbleText, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
        Box(Modifier.clickable(onClick = onProfile)) { AvatarImage(player.nickname, player.avatarPath, 38.dp) }
    }
}

private fun decodeAvatar(context: Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    require(opts.outWidth > 0 && opts.outHeight > 0) { "无法读取头像图片" }
    var sample = 1
    while (maxOf(opts.outWidth, opts.outHeight) / sample > 768) sample *= 2
    opts.inJustDecodeBounds = false
    opts.inSampleSize = sample
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: error("无法解码头像")
}

@Composable
internal fun PlayerProfile(world: World, player: WorldPlayer, onClose: () -> Unit, onSave: (WorldPlayer) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(world.id) { mutableStateOf(player.nickname) }
    var chosenUri by rememberSaveable(world.id) { mutableStateOf<String?>(null) }
    var useDefault by rememberSaveable(world.id) { mutableStateOf(false) }
    var photo by remember(chosenUri) { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(chosenUri) {
        val uri = chosenUri ?: return@LaunchedEffect
        try {
            photo = withContext(Dispatchers.IO) { decodeAvatar(context, Uri.parse(uri)) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "读取头像失败"; chosenUri = null }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { chosenUri = uri.toString(); useDefault = false; error = "" }
    }
    AlertDialog(onDismissRequest = { if (!saving) onClose() }, title = { Text("玩家主页") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(world.name, style = MaterialTheme.typography.titleMedium)
                val preview = photo
                if (preview != null) {
                    Image(preview.asImageBitmap(), "玩家头像", Modifier.size(80.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                } else AvatarImage(name, if (useDefault) "" else player.avatarPath, 80.dp)
                Row {
                    TextButton(enabled = !saving, onClick = { picker.launch("image/*") }) { Text("更换头像") }
                    TextButton(enabled = !saving, onClick = { chosenUri = null; useDefault = true }) { Text("恢复默认头像") }
                }
                OutlinedTextField(name, { name = it }, singleLine = true, enabled = !saving, label = { Text("本世界昵称") })
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && name.isNotBlank() && (chosenUri == null || photo != null), onClick = {
                val newPhoto = photo
                saving = true
                scope.launch {
                    var newFile: File? = null
                    try {
                        val folder = File(context.filesDir, "worlds/${world.id}/player-avatars")
                        val path = if (newPhoto != null) withContext(Dispatchers.IO) {
                            folder.mkdirs()
                            val file = File.createTempFile("player-", ".png", folder)
                            newFile = file
                            file.outputStream().use { check(newPhoto.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            file.absolutePath
                        } else if (useDefault) "" else player.avatarPath
                        onSave(WorldPlayer(name.trim(), path))
                        newFile = null
                        val old = File(player.avatarPath)
                        if (old.parentFile == folder && player.avatarPath != path) old.delete()
                        onClose()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "保存失败" }
                    finally { newFile?.delete(); saving = false }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onClose) { Text("取消") } })
}
