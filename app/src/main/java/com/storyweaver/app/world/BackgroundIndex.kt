package com.storyweaver.app.world

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackgroundIndex(
    val chapters: Map<String, String> = emptyMap(),
    val images: Map<String, Set<String>> = emptyMap(),
    val defaultPath: String? = null
) {
    fun resolve(sourceChapter: String?, scenePath: String?, manualPath: String, automatic: Boolean): String =
        if (automatic) chapters[sourceChapter] ?: scenePath ?: defaultPath ?: manualPath else manualPath

    fun match(paragraphs: List<String>): String? {
        for (text in paragraphs.asReversed()) {
            var bestEnd = -1
            var bestLength = 0
            var best: String? = null
            for ((path, keywords) in images) for (keyword in keywords) {
                val start = text.lastIndexOf(keyword, ignoreCase = true)
                if (start < 0) continue
                val end = start + keyword.length
                if (end > bestEnd || (end == bestEnd && keyword.length > bestLength)) {
                    bestEnd = end
                    bestLength = keyword.length
                    best = path
                }
            }
            if (best != null) return best
        }
        return null
    }
}

private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
private val directoryHints = listOf("background", "scene", "cover", "images", "背景", "场景", "封面", "插图")
private val coverNames = setOf("cover", "background", "default", "封面", "默认", "默认背景")
private val fileFields = listOf("path", "file", "src", "image", "background", "cover", "url")
private val labelFields = listOf("name", "title", "scene", "location", "locations", "tags", "keywords", "chapter", "地点", "场景")
private val tokenSeparator = Regex("""[,，、;；|#]+""")
private val filenamePrefix = Regex("""^(?:(?:bg|background|scene|image|cover)[_ -]*)?\d+[_ .-]*""", RegexOption.IGNORE_CASE)

private fun strings(value: Any?): List<String> = when (value) {
    is String -> value.split(tokenSeparator).map { it.trim() }.filter { it.isNotEmpty() }
    is JSONArray -> (0 until value.length()).flatMap { strings(value.opt(it)) }
    else -> emptyList()
}

internal fun buildBackgroundIndex(directory: File): BackgroundIndex {
    val root = directory.canonicalFile
    if (!root.isDirectory) return BackgroundIndex()
    val images = linkedMapOf<String, MutableSet<String>>()
    val chapters = mutableMapOf<String, String>()
    val references = mutableMapOf<String, String>()
    var defaultPath: String? = null

    fun register(raw: String, labels: List<String>): String? {
        if (raw.isBlank() || File(raw).isAbsolute) return null
        val file = File(root, raw).canonicalFile
        if (!file.path.startsWith(root.path + File.separator) || !file.isFile ||
            file.extension.lowercase() !in imageExtensions) return null
        val relative = file.relativeTo(root).invariantSeparatorsPath.lowercase()
        if (relative.split('/').any { it.startsWith("avatar") || it.startsWith("portrait") || it.contains("头像") } ||
            (relative.startsWith("members/") && relative.contains("avatar"))) return null
        val stem = file.nameWithoutExtension.replace(filenamePrefix, "").trim(' ', '_', '-')
        val keys = images.getOrPut(file.path) { linkedSetOf() }
        (labels + stem + stem.split('_', '-')).map { it.trim() }
            .filter { it.isNotBlank() && it.any(Char::isLetter) && it.lowercase() !in coverNames }
            .forEach { keys.add(it) }
        return file.path
    }

    fun image(value: Any?, labels: List<String>): String? = when (value) {
        is String -> register(value, labels) ?: references[value]?.also { images[it]?.addAll(labels.filter(String::isNotBlank)) }
        is JSONObject -> {
            val names = labelFields.flatMap { strings(value.opt(it)) }
            val keys = (labels + names).filter { it.isNotBlank() }
            fileFields.firstNotNullOfOrNull { field ->
                value.opt(field)?.let { image(it, keys) }
            } ?: references[value.optString("id")]?.also { images[it]?.addAll(keys) }
        }
        else -> null
    }

    fun collect(value: Any?, label: String? = null) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) collect(value.opt(i), label)
            is JSONObject -> {
                if (fileFields.any { value.has(it) }) {
                    val path = image(value, listOfNotNull(label)) ?: return
                    val aliases = listOfNotNull(label) + listOf("id", "key", "name", "title").flatMap { strings(value.opt(it)) }
                    aliases.forEach { references[it] = path }
                    if (value.optBoolean("default") && defaultPath == null) defaultPath = path
                } else {
                    value.keys().forEach { key -> collect(value.opt(key), key) }
                }
            }
            is String -> image(value, listOfNotNull(label))?.let { path -> label?.let { references[it] = path } }
        }
    }

    val manifestFile = File(root, "manifest.json").canonicalFile
    val manifest = if (manifestFile.parentFile == root && manifestFile.isFile)
        runCatching { JSONObject(manifestFile.readText()) }.getOrNull() else null
    val world = manifest?.optJSONObject("world")
    val sections = listOfNotNull(world, manifest)
    for (section in sections) {
        collect(section.opt("backgrounds"))
        collect(section.opt("scenes"))
    }
    defaultPath = sections.firstNotNullOfOrNull { section ->
        listOf("background", "cover").firstNotNullOfOrNull { image(section.opt(it), emptyList()) }
    } ?: defaultPath
    for (section in sections) {
        val entries = section.optJSONArray("chapters") ?: continue
        for (i in 0 until entries.length()) {
            val chapter = entries.optJSONObject(i) ?: continue
            val title = chapter.optString("title").ifBlank { chapter.optString("name") }
            if (title.isBlank()) continue
            val labels = listOf(title) + strings(chapter.opt("location")) + strings(chapter.opt("tags"))
            val path = listOf("background", "scene", "cover", "image").firstNotNullOfOrNull {
                image(chapter.opt(it), labels)
            } ?: continue
            chapters["${chapter.optString("volume").ifBlank { "未分卷" }}/$title"] = path
        }
    }

    val scanned = root.walkTopDown().onEnter { it.canonicalFile == it.absoluteFile }
        .filter { it.isFile && it.extension.lowercase() in imageExtensions }
        .sortedBy { it.path }
    for (file in scanned) {
        val relative = file.relativeTo(root).invariantSeparatorsPath
        val folders = relative.substringBeforeLast('/', "").lowercase().split('/')
        val defaultName = file.nameWithoutExtension.lowercase() in coverNames
        if (!defaultName && folders.none { part -> directoryHints.any(part::contains) }) continue
        val path = register(relative, emptyList()) ?: continue
        if (defaultPath == null && (defaultName || folders.any { it.contains("cover") || it.contains("封面") })) {
            defaultPath = path
        }
    }
    return BackgroundIndex(chapters, images, defaultPath)
}
