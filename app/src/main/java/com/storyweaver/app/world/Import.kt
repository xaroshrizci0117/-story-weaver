package com.storyweaver.app.world

import android.content.Context
import android.net.Uri
import com.storyweaver.app.data.Character
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.World
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

data class SourceChapter(
    val volume: String,
    val title: String,
    val file: File,
    val exists: Boolean
)

suspend fun importSuzuPackage(
    context: Context,
    uri: Uri,
    store: Store
): World = withContext(Dispatchers.IO) {
    val id = UUID.randomUUID().toString()
    val dir = File(context.filesDir, "worlds/$id").apply { mkdirs() }
    try {
        var total = 0L
        val stream = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
        stream.use { input ->
            ZipInputStream(input).use { zip ->
                var count = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(++count <= 20000) { "世界包内文件数量超过上限" }
                    val out = File(dir, entry.name).canonicalFile
                    require(out.path.startsWith(dir.canonicalPath + File.separator)) { "检测到非法压缩路径" }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { dst ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                total += n
                                require(total <= 256L * 1024 * 1024) { "解压体积超过 256MB 限制" }
                                dst.write(buf, 0, n)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }

        fun resolveSafe(path: String): File {
            val f = File(dir, path).canonicalFile
            require(f.path.startsWith(dir.canonicalPath + File.separator)) { "非法资源路径：$path" }
            return f
        }

        var manifestFile = resolveSafe("manifest.json")
        if (!manifestFile.isFile) {
            val topDirs = dir.listFiles()?.filter { it.isDirectory && it.name != "__MACOSX" }.orEmpty()
            val nested = topDirs.singleOrNull()?.let { File(it, "manifest.json") }
            if (nested != null && nested.isFile) {
                val wrapper = topDirs.single()
                val tempWrapper = File(dir, "__unwrap_${UUID.randomUUID()}")
                val sourceDir = if (wrapper.renameTo(tempWrapper)) tempWrapper else wrapper
                sourceDir.listFiles()?.forEach { child ->
                    val target = File(dir, child.name)
                    if (!child.renameTo(target)) {
                        child.copyRecursively(target, overwrite = true)
                    }
                }
                sourceDir.deleteRecursively()
                manifestFile = resolveSafe("manifest.json")
            }
        }
        require(manifestFile.isFile) { "世界包缺少 manifest.json" }
        val m = JSONObject(manifestFile.readText())
        require(m.optString("format") == "suzu-world-package" && m.optInt("version") == 3) {
            "仅支持 Suzu v3 世界包格式"
        }

        val w = m.getJSONObject("world")
        val settingFile = resolveSafe(w.getString("setting"))
        val world = World(
            id = id,
            name = w.getString("name"),
            setting = if (settingFile.isFile) settingFile.readText() else ""
        )

        val members = m.optJSONArray("members") ?: org.json.JSONArray()
        val chars = (0 until members.length()).mapNotNull { i ->
            val c = members.optJSONObject(i) ?: return@mapNotNull null
            val key = c.optString("key").ifBlank { return@mapNotNull null }
            val personaFile = runCatching { resolveSafe("members/$key/definition/persona.md") }.getOrNull()
            val avatarPath = c.optString("avatar")
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { resolveSafe(it) }.getOrNull() }
                ?.takeIf { it.isFile }
                ?.absolutePath
                .orEmpty()
            Character(
                worldId = id,
                id = key,
                name = c.optString("name", key),
                persona = if (personaFile != null && personaFile.isFile) personaFile.readText() else c.optString("title"),
                avatar = avatarPath
            )
        }
        store.importWorld(world, chars)
        world
    } catch (e: Exception) {
        dir.deleteRecursively()
        throw e
    }
}

fun loadChapterIndex(context: Context, worldId: String): List<SourceChapter> {
    val root = File(context.filesDir, "worlds/$worldId")
    if (!root.isDirectory) return emptyList()
    return runCatching {
        val manifestFile = File(root, "manifest.json")
        if (!manifestFile.isFile) return emptyList()
        val manifest = JSONObject(manifestFile.readText())
        val array = manifest.optJSONArray("chapters")
            ?: manifest.optJSONObject("world")?.optJSONArray("chapters")
            ?: return emptyList()
        (0 until array.length()).mapNotNull { i ->
            val c = array.optJSONObject(i) ?: return@mapNotNull null
            val title = c.optString("title").ifBlank { c.optString("name") }
            val path = c.optString("path").ifBlank { c.optString("file") }
            if (title.isBlank() || path.isBlank()) return@mapNotNull null
            val file = File(root, path).canonicalFile
            val safe = file.path.startsWith(root.canonicalPath + File.separator)
            if (!safe) return@mapNotNull null
            SourceChapter(
                volume = c.optString("volume").ifBlank { "未分卷" },
                title = title,
                file = file,
                exists = file.isFile
            )
        }
    }.getOrDefault(emptyList())
}

/**
 * Copies a user-picked image into private app storage and returns its absolute path.
 */
suspend fun copyImageToAppStorage(
    context: Context,
    uri: Uri,
    subdir: String,
    filename: String
): String = withContext(Dispatchers.IO) {
    val dir = File(context.filesDir, subdir).apply { mkdirs() }
    val out = File(dir, "$filename.img")
    val input = context.contentResolver.openInputStream(uri) ?: error("无法读取图片")
    input.use { src ->
        out.outputStream().use { dst ->
            src.copyTo(dst)
        }
    }
    out.absolutePath
}

fun loadBackgroundIndex(context: Context, worldId: String): BackgroundIndex {
    val worlds = File(context.filesDir, "worlds").canonicalFile
    val root = File(worlds, worldId).canonicalFile
    if (root.parentFile != worlds) return BackgroundIndex()
    return buildBackgroundIndex(root)
}
