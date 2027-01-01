package com.storyweaver.app.world

import com.storyweaver.app.data.Character
import com.storyweaver.app.data.RewrittenChapterMeta
import com.storyweaver.app.data.TimelineDivergence
import org.json.JSONArray
import org.json.JSONObject

enum class ChapterTimelineState {
    ORIGINAL,
    AFFECTED,
    REWRITTEN
}

fun chapterKey(volume: String, title: String): String = "$volume/$title"

fun chapterKey(chapter: SourceChapter): String = chapterKey(chapter.volume, chapter.title)

fun chapterIndexOf(sourceChapter: String?, chapters: List<SourceChapter>): Int {
    if (sourceChapter.isNullOrBlank()) return -1
    return chapters.indexOfFirst { chapterKey(it) == sourceChapter }
}

/**
 * Determines whether a chapter still matches the original novel, needs rewriting due to
 * upstream interventions, or already has an up-to-date rewritten version.
 */
fun resolveChapterTimelineState(
    chapterIndex: Int,
    divergences: List<TimelineDivergence>,
    rewrittenMeta: RewrittenChapterMeta?
): ChapterTimelineState {
    if (chapterIndex < 0) return ChapterTimelineState.ORIGINAL
    val upstream = divergences.filter { it.chapterIndex < chapterIndex && it.summary.isNotBlank() }
    if (upstream.isEmpty()) return ChapterTimelineState.ORIGINAL
    val latestRevision = upstream.maxOf { it.revision }
    return if (rewrittenMeta != null && rewrittenMeta.basedOnRevision >= latestRevision) {
        ChapterTimelineState.REWRITTEN
    } else {
        ChapterTimelineState.AFFECTED
    }
}

fun formatDivergenceContext(divergences: List<TimelineDivergence>): String =
    divergences
        .filter { it.summary.isNotBlank() }
        .sortedBy { it.chapterIndex }
        .joinToString("\n") { d ->
            "- 《${d.chapterKey.substringAfter('/')}》：${d.summary.trim()}"
        }

/**
 * Caps very long source chapters so rewriting stays fast and within model context/output limits.
 * Preserves the opening, middle, and ending segments when a chapter exceeds [maxTotalChars].
 */
fun capChapterParagraphsForRewrite(
    paragraphs: List<String>,
    maxTotalChars: Int = 10500
): List<String> {
    if (paragraphs.isEmpty()) return emptyList()
    val totalChars = paragraphs.sumOf { it.length + 1 }
    if (totalChars <= maxTotalChars) return paragraphs

    val budget = (maxTotalChars / 3).coerceAtLeast(1000)
    val head = mutableListOf<String>()
    var headLen = 0
    var headEndIdx = 0
    for (i in paragraphs.indices) {
        val p = paragraphs[i]
        if (head.isNotEmpty() && headLen + p.length + 1 > budget) break
        head.add(p)
        headLen += p.length + 1
        headEndIdx = i + 1
    }

    val tail = mutableListOf<String>()
    var tailLen = 0
    var tailStartIdx = paragraphs.size
    for (i in paragraphs.lastIndex downTo headEndIdx) {
        val p = paragraphs[i]
        if (tail.isNotEmpty() && tailLen + p.length + 1 > budget) break
        tail.add(0, p)
        tailLen += p.length + 1
        tailStartIdx = i
    }

    val mid = mutableListOf<String>()
    if (tailStartIdx > headEndIdx) {
        val midCenter = (headEndIdx + tailStartIdx) / 2
        var midLen = 0
        for (i in midCenter until tailStartIdx) {
            val p = paragraphs[i]
            if (mid.isNotEmpty() && midLen + p.length + 1 > budget) break
            mid.add(p)
            midLen += p.length + 1
        }
    }

    return buildList {
        addAll(head)
        if (mid.isNotEmpty()) {
            add("（……原著中间部分过渡段落已压缩，请结合世界线变动自然衔接……）")
            addAll(mid)
        }
        if (tail.isNotEmpty()) {
            add("（……以下承接原著本章后半段与结尾……）")
            addAll(tail)
        }
    }
}

/**
 * Splits chapter paragraphs into chunks within [maxChunkChars] without breaking paragraphs.
 */
fun splitChapterForRewrite(
    paragraphs: List<String>,
    maxChunkChars: Int = 3500
): List<List<String>> {
    if (paragraphs.isEmpty()) return emptyList()
    val chunks = mutableListOf<List<String>>()
    var current = mutableListOf<String>()
    var length = 0
    for (p in paragraphs) {
        val added = if (current.isEmpty()) p.length else p.length + 1
        if (current.isNotEmpty() && length + added > maxChunkChars) {
            chunks.add(current)
            current = mutableListOf(p)
            length = p.length
        } else {
            current.add(p)
            length += added
        }
    }
    if (current.isNotEmpty()) chunks.add(current)
    return chunks
}

fun buildChapterRewriteMessages(
    worldName: String,
    worldSetting: String,
    cast: List<Character>,
    chapter: SourceChapter,
    originalChunkText: String,
    upstreamDivergences: List<TimelineDivergence>,
    styleHint: String,
    chunkIndex: Int = 0,
    totalChunks: Int = 1,
    previousRewrittenTail: String = "",
    livingWorldProtocol: Boolean = true
): JSONArray {
    val personas = cast.joinToString("\n\n") { c -> "${c.name}\n${c.persona.take(180)}" }
    val systemPrompt = buildString {
        appendLine("你是小说世界线演进编辑，负责根据玩家在前面章节中的介入，改写后续原著章节。")
        appendLine("【核心原则】")
        appendLine("1. 总体贴合原著：尽量保留原著的整体剧情框架、核心主线事件、场景顺序、人物核心性格与叙事氛围，不要脱离原著太远，不要无故魔改或删掉与玩家介入无关的原著内容。")
        appendLine("2. 严格落实因果变动：必须忠实体现【此前世界线变动】带来的蝴蝶效应（如角色生死、状态、立场、好感、已知情报、物品归属或关键事件的变化）。凡与既定变动冲突的原著情节与台词，必须自然改写为合乎新因果的发展。")
        appendLine("3. 严禁擅自替玩家行动：若玩家未在本章亲自出场，只写世界与角色因玩家过往行为产生的连锁反应，不要凭空编造玩家在本章的新发言。在保留关键事件、因果变动与核心对白的前提下，可适度精简未受影响的冗长过渡描写，避免篇幅过长。")
        appendLine("4. 格式要求：")
        if (chunkIndex == 0) {
            appendLine("   - 第一行必须单独输出「【章节标题】章节名」（如果剧情变动影响到了原标题含义，请顺势微调为贴合新剧情的章节名；否则沿用原标题）。")
            appendLine("   - 从第二行开始输出完整改写后的章节正文。")
        } else {
            appendLine("   - 这是同一章节的后续段落，不要再输出章节标题，直接紧接上文改写后的结尾继续输出正文。")
        }
        appendLine("   - 角色发言必须单独一行，使用「角色姓名：动作与台词」格式（台词放引号内，动作神态放引号外）；纯旁白另起一行，不加角色名或冒号。")
        appendLine("   - 只输出章节内容，不要输出任何说明、总结、注释或 Markdown 代码块标记。")
        if (livingWorldProtocol) {
            appendLine(LIVING_WORLD_REWRITE_BRIEF)
        }
        appendLine(styleHint)
        if (worldSetting.isNotBlank()) {
            appendLine("世界观摘要（《$worldName》）：\n${worldSetting.take(600)}")
        }
        if (personas.isNotBlank()) {
            appendLine("主要角色设定：\n${personas.take(1200)}")
        }
    }

    val userPrompt = buildString {
        appendLine("【目标原著章节】${chapter.volume} / 《${chapter.title}》" +
            if (totalChunks > 1) "（第 ${chunkIndex + 1}/$totalChunks 段）" else "")
        appendLine("【此前世界线变动（按章节时间顺序，已真实发生）】")
        appendLine(formatDivergenceContext(upstreamDivergences))
        if (previousRewrittenTail.isNotBlank()) {
            appendLine("【本章前文已改写的结尾（请无缝衔接）】")
            appendLine(previousRewrittenTail)
        }
        appendLine("【原著本章正文（以此为基础进行贴合原著的因果改写）】")
        append(originalChunkText)
    }

    return JSONArray()
        .put(JSONObject().put("role", "system").put("content", systemPrompt))
        .put(JSONObject().put("role", "user").put("content", userPrompt))
}

/**
 * Parses the LLM rewrite output into (rewrittenTitle, normalizedBody).
 * Resilient to missing title prefixes or fenced code blocks.
 */
fun parseRewrittenChapterOutput(raw: String, fallbackTitle: String): Pair<String, String> {
    var cleaned = raw.trim()
    if (cleaned.startsWith("```")) {
        cleaned = cleaned.substringAfter('\n', "").removeSuffix("```").trim()
    }
    val lines = cleaned.lines().map { it.trim() }.filter { it.isNotBlank() }
    require(lines.isNotEmpty()) { "改写章节返回内容为空" }

    val first = lines.first()
    val titlePrefixes = listOf("【章节标题】", "章节标题：", "章节标题:")
    val matchedPrefix = titlePrefixes.firstOrNull { first.startsWith(it) }
    val (title, bodyLines) = if (matchedPrefix != null) {
        val extracted = first.removePrefix(matchedPrefix).trim()
            .removePrefix("《").removeSuffix("》").trim()
            .ifBlank { fallbackTitle }
        extracted to lines.drop(1)
    } else {
        fallbackTitle to lines
    }
    val body = bodyLines.joinToString("\n").trim()
    require(body.isNotBlank()) { "改写章节缺少正文内容" }
    return title to body
}
