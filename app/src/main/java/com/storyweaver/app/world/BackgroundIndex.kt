package com.storyweaver.app.world

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ChapterBgCue(
    val paragraphIndex: Int,
    val path: String
)

data class BackgroundIndex(
    val chapters: Map<String, String> = emptyMap(),
    val images: Map<String, Set<String>> = emptyMap(),
    val defaultPath: String? = null,
    val chapterScenes: Map<String, Map<String, Set<String>>> = emptyMap(),
    val chapterCues: Map<String, List<ChapterBgCue>> = emptyMap(),
    val references: Map<String, String> = emptyMap()
) {
    fun resolve(sourceChapter: String?, scenePath: String?, manualPath: String, automatic: Boolean): String =
        if (automatic) chapters[sourceChapter] ?: scenePath ?: defaultPath ?: manualPath else manualPath

    /**
     * Resolves the active background with plot-specific priority:
     * 1. Current plot/scene match in the active view ([matchedPlotScene])
     * 2. Chapter-bound default background ([chapters])
     * 3. Inherited scene from earlier in the branch ([inheritedScene])
     * 4. World package default/cover background ([defaultPath])
     * 5. User manual background ([manualPath])
     */
    fun resolveActive(
        sourceChapter: String?,
        matchedPlotScene: String?,
        inheritedScene: String?,
        manualPath: String,
        automatic: Boolean
    ): String = if (automatic) {
        matchedPlotScene ?: chapters[sourceChapter] ?: inheritedScene ?: defaultPath ?: manualPath
    } else {
        manualPath
    }

    fun match(
        paragraphs: List<String>,
        sourceChapter: String? = null,
        currentParagraphIndex: Int = -1
    ): String? {
        // 1. Explicit inline background tag in visible text, e.g. [bg: xxx.jpg] / [背景：雨夜]
        for (text in paragraphs.asReversed()) {
            val inlineHit = matchInlineTag(text)
            if (inlineHit != null) return inlineHit
        }

        // 2. Chapter-scoped plot scenes matched by keyword in visible paragraphs
        val scoped = sourceChapter?.let { chapterScenes[it] }
        if (!scoped.isNullOrEmpty()) {
            val scopedHit = matchKeywordMap(paragraphs, scoped)
            if (scopedHit != null) return scopedHit
        }

        // 3. Chapter-scoped paragraph-index cues (triggers at or before currentParagraphIndex)
        if (sourceChapter != null && currentParagraphIndex >= 0) {
            val cues = chapterCues[sourceChapter]
            if (!cues.isNullOrEmpty()) {
                val cueHit = cues.lastOrNull { it.paragraphIndex <= currentParagraphIndex }?.path
                if (cueHit != null) return cueHit
            }
        }

        // 4. Global scene keyword match
        return matchKeywordMap(paragraphs, images)
    }

    private fun matchInlineTag(text: String): String? {
        val matches = inlineBgTagRegex.findAll(text).toList()
        if (matches.isEmpty()) return null
        for (m in matches.asReversed()) {
            val token = m.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: continue
            references[token]?.let { return it }
            val lower = token.lowercase()
            references.entries.firstOrNull { it.key.equals(token, ignoreCase = true) }?.value?.let { return it }
            images.keys.firstOrNull { path ->
                val file = File(path)
                file.name.equals(token, ignoreCase = true) ||
                    file.nameWithoutExtension.equals(token, ignoreCase = true) ||
                    path.lowercase().endsWith("/$lower")
            }?.let { return it }
            images.entries.firstOrNull { (_, kws) ->
                kws.any { it.equals(token, ignoreCase = true) }
            }?.key?.let { return it }
        }
        return null
    }

    private fun matchKeywordMap(paragraphs: List<String>, pool: Map<String, Set<String>>): String? {
        for (text in paragraphs.asReversed()) {
            var bestEnd = -1
            var bestLength = 0
            var best: String? = null
            for ((path, keywords) in pool) for (keyword in keywords) {
                if (keyword.isBlank()) continue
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
private val directoryHints = listOf(
    "background", "bg", "scene", "cover", "images", "img", "cg", "art",
    "asset", "media", "picture", "chapter", "story", "episode",
    "背景", "场景", "封面", "插图", "剧情", "章节"
)
private val coverNames = setOf("cover", "background", "default", "封面", "默认", "默认背景")
private val fileFields = listOf(
    "path", "file", "src", "image", "background", "bg", "bgImage",
    "backgroundImage", "cover", "coverImage", "img", "asset", "picture", "url"
)
private val chapterBgFields = listOf(
    "background", "bg", "bgImage", "backgroundImage", "scene", "cover", "coverImage", "image", "img"
)
private val labelFields = listOf(
    "name", "title", "scene", "location", "locations", "tags", "keywords", "chapter",
    "trigger", "triggers", "cue", "cues", "match", "event", "plot", "地点", "场景", "关键词", "剧情", "触发"
)
private val tokenSeparator = Regex("""[,，、;；|#]+""")
private val filenamePrefix = Regex("""^(?:(?:bg|background|scene|image|cover|cg|ch|chapter)[_ -]*)?\d+[_ .-]*""", RegexOption.IGNORE_CASE)
private val inlineBgTagRegex = Regex(
    """(?:\[\s*(?:bg|background|scene|背景|场景)\s*[:：]\s*([^\]]+)\]|<!--\s*(?:bg|background|scene|背景|场景)\s*[:：]\s*([^-]+)-->)""",
    RegexOption.IGNORE_CASE
)

private fun strings(value: Any?): List<String> = when (value) {
    is String -> value.split(tokenSeparator).map { it.trim() }.filter { it.isNotEmpty() }
    is JSONArray -> (0 until value.length()).flatMap { strings(value.opt(it)) }
    else -> emptyList()
}

private fun parseParagraphIndex(obj: JSONObject): Int? {
    for (field in listOf("paragraph", "paragraphIndex", "startParagraph", "start_paragraph", "line", "index", "at")) {
        if (!obj.has(field) || obj.isNull(field)) continue
        val raw = obj.opt(field)
        val num = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
        if (num != null && num >= 0) return num
    }
    return null
}

internal fun buildBackgroundIndex(directory: File): BackgroundIndex {
    val root = directory.canonicalFile
    if (!root.isDirectory) return BackgroundIndex()
    val images = linkedMapOf<String, MutableSet<String>>()
    val chapters = mutableMapOf<String, String>()
    val chapterScenes = linkedMapOf<String, LinkedHashMap<String, MutableSet<String>>>()
    val chapterCues = linkedMapOf<String, MutableList<ChapterBgCue>>()
    val references = mutableMapOf<String, String>()
    val chapterMeta = mutableListOf<Triple<String, String, String>>() // (chapterKey, chapterId, chapterFileStem)
    var defaultPath: String? = null

    fun extractKeywords(file: File, labels: List<String>): Set<String> {
        val stem = file.nameWithoutExtension.replace(filenamePrefix, "").trim(' ', '_', '-')
        val out = linkedSetOf<String>()
        (labels + stem + stem.split('_', '-')).map { it.trim() }
            .filter { it.isNotBlank() && it.any(Char::isLetter) && it.lowercase() !in coverNames }
            .forEach { out.add(it) }
        return out
    }

    fun register(raw: String, labels: List<String>, baseDir: File = root): String? {
        if (raw.isBlank() || File(raw).isAbsolute) return null
        var file = File(baseDir, raw).canonicalFile
        if (!file.isFile && baseDir != root) {
            file = File(root, raw).canonicalFile
        }
        if (!file.path.startsWith(root.path + File.separator) || !file.isFile ||
            file.extension.lowercase() !in imageExtensions) return null
        val relative = file.relativeTo(root).invariantSeparatorsPath.lowercase()
        if (relative.split('/').any { it.startsWith("avatar") || it.startsWith("portrait") || it.contains("头像") } ||
            (relative.startsWith("members/") && relative.contains("avatar"))) return null
        val keys = images.getOrPut(file.path) { linkedSetOf() }
        keys.addAll(extractKeywords(file, labels))
        references.putIfAbsent(file.name, file.path)
        references.putIfAbsent(file.nameWithoutExtension, file.path)
        references.putIfAbsent(file.relativeTo(root).invariantSeparatorsPath, file.path)
        return file.path
    }

    fun registerChapterScene(chapterKey: String, path: String, labels: List<String>, paragraphIdx: Int? = null) {
        val file = File(path)
        val scopedMap = chapterScenes.getOrPut(chapterKey) { linkedMapOf() }
        val kwSet = scopedMap.getOrPut(path) { linkedSetOf() }
        kwSet.addAll(extractKeywords(file, labels))
        if (paragraphIdx != null) {
            chapterCues.getOrPut(chapterKey) { mutableListOf() }.add(ChapterBgCue(paragraphIdx, path))
        }
    }

    fun image(value: Any?, labels: List<String>, baseDir: File = root): String? = when (value) {
        is String -> register(value, labels, baseDir)
            ?: references[value]?.also { images[it]?.addAll(labels.filter(String::isNotBlank)) }
        is JSONObject -> {
            val names = labelFields.flatMap { strings(value.opt(it)) }
            val keys = (labels + names).filter { it.isNotBlank() }
            fileFields.firstNotNullOfOrNull { field ->
                value.opt(field)?.let { image(it, keys, baseDir) }
            } ?: references[value.optString("id")]?.also { images[it]?.addAll(keys) }
        }
        else -> null
    }

    fun collect(value: Any?, label: String? = null, baseDir: File = root) {
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) collect(value.opt(i), label, baseDir)
            is JSONObject -> {
                if (fileFields.any { value.has(it) }) {
                    val path = image(value, listOfNotNull(label), baseDir) ?: return
                    val aliases = listOfNotNull(label) + listOf("id", "key", "name", "title").flatMap { strings(value.opt(it)) }
                    aliases.forEach { references[it] = path }
                    if (value.optBoolean("default") && defaultPath == null) defaultPath = path
                } else {
                    value.keys().forEach { key -> collect(value.opt(key), key, baseDir) }
                }
            }
            is String -> image(value, listOfNotNull(label), baseDir)?.let { path -> label?.let { references[it] = path } }
        }
    }

    fun collectChapterEntries(entries: JSONArray, baseDir: File = root) {
        for (i in 0 until entries.length()) {
            val chapter = entries.optJSONObject(i) ?: continue
            val title = chapter.optString("title").ifBlank { chapter.optString("name") }
            if (title.isBlank()) continue
            val volume = chapter.optString("volume").ifBlank { "未分卷" }
            val chapterKey = "$volume/$title"
            val chId = chapter.optString("id").ifBlank { chapter.optString("key") }
            val chFilePath = chapter.optString("path").ifBlank { chapter.optString("file") }
            val chFile = if (chFilePath.isNotBlank()) File(root, chFilePath).canonicalFile else null
            val chDir = chFile?.parentFile?.takeIf { it.isDirectory && it.path.startsWith(root.path) } ?: baseDir
            val chStem = chFile?.nameWithoutExtension.orEmpty()
            chapterMeta.add(Triple(chapterKey, chId, chStem))

            val labels = listOf(title) + strings(chapter.opt("location")) + strings(chapter.opt("tags"))
            val directPath = chapterBgFields.firstNotNullOfOrNull { field ->
                image(chapter.opt(field), labels, chDir)
            }
            if (directPath != null) {
                chapters[chapterKey] = directPath
            }

            // Collect per-chapter plot/scene background lists
            for (listField in listOf("scenes", "backgrounds", "bgs", "cgs", "events", "images")) {
                val arr = chapter.optJSONArray(listField) ?: continue
                for (j in 0 until arr.length()) {
                    val item = arr.opt(j) ?: continue
                    when (item) {
                        is String -> {
                            val p = image(item, emptyList(), chDir) ?: continue
                            registerChapterScene(chapterKey, p, emptyList())
                            if (chapterKey !in chapters) chapters[chapterKey] = p
                        }
                        is JSONObject -> {
                            val itemLabels = labelFields.flatMap { strings(item.opt(it)) }
                            val p = image(item, itemLabels, chDir) ?: continue
                            val pIdx = parseParagraphIndex(item)
                            registerChapterScene(chapterKey, p, itemLabels, pIdx)
                            if (chapterKey !in chapters && (pIdx == null || pIdx == 0)) {
                                chapters[chapterKey] = p
                            }
                        }
                    }
                }
            }

            // Auto-bind sibling image with the exact same stem as the chapter file (e.g. C001.txt -> C001.jpg)
            if (chapterKey !in chapters && chFile != null && chStem.isNotBlank()) {
                for (ext in imageExtensions) {
                    val sibling = File(chDir, "$chStem.$ext")
                    if (sibling.isFile) {
                        val rel = sibling.relativeTo(root).invariantSeparatorsPath
                        register(rel, labels)?.let { chapters[chapterKey] = it }
                        break
                    }
                }
            }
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
        collect(section.opt("bgs"))
        collect(section.opt("cgs"))
    }
    defaultPath = sections.firstNotNullOfOrNull { section ->
        listOf("background", "bg", "cover").firstNotNullOfOrNull { image(section.opt(it), emptyList()) }
    } ?: defaultPath
    for (section in sections) {
        val entries = section.optJSONArray("chapters") ?: continue
        collectChapterEntries(entries)
    }

    // Also inspect common companion JSON files (e.g. scenes.json, backgrounds.json, world/scenes.json)
    val companionNames = listOf(
        "scenes.json", "backgrounds.json", "chapters.json",
        "world/scenes.json", "world/backgrounds.json",
        "assets/scenes.json", "assets/backgrounds.json"
    )
    for (relJson in companionNames) {
        val jf = File(root, relJson).canonicalFile
        if (!jf.path.startsWith(root.path + File.separator) || !jf.isFile) continue
        val raw = runCatching { jf.readText().trim() }.getOrNull() ?: continue
        val baseDir = jf.parentFile ?: root
        if (raw.startsWith("{")) {
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            collect(obj.opt("backgrounds"), baseDir = baseDir)
            collect(obj.opt("scenes"), baseDir = baseDir)
            obj.optJSONArray("chapters")?.let { collectChapterEntries(it, baseDir) }
            if (!obj.has("backgrounds") && !obj.has("scenes") && !obj.has("chapters")) {
                collect(obj, baseDir = baseDir)
            }
        } else if (raw.startsWith("[")) {
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: continue
            collect(arr, baseDir = baseDir)
        }
    }

    // Walk package files to discover scene/chapter images in any background/scene/chapter/bg/cg/art folder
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
        // Associate chapter-named folders or prefixed files (e.g. backgrounds/C001/雨夜.jpg or bg/C001_雨夜.jpg)
        val stemLower = file.nameWithoutExtension.lowercase()
        for ((chKey, chId, chStem) in chapterMeta) {
            val tokens = listOf(chId, chStem).map { it.lowercase() }.filter { it.length >= 2 }
            if (tokens.isEmpty()) continue
            val matchedChapter = tokens.any { tok ->
                folders.any { it == tok } ||
                    stemLower == tok ||
                    stemLower.startsWith("${tok}_") ||
                    stemLower.startsWith("${tok}-")
            }
            if (matchedChapter) {
                registerChapterScene(chKey, path, emptyList())
                if (chKey !in chapters) chapters[chKey] = path
            }
        }
    }

    // Sort paragraph-index cues chronologically for each chapter
    val sortedCues = chapterCues.mapValues { (_, list) -> list.sortedBy { it.paragraphIndex } }
    return BackgroundIndex(chapters, images, defaultPath, chapterScenes, sortedCues, references)
}
