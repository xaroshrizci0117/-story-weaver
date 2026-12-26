package com.storyweaver.app.world

import com.storyweaver.app.data.Character
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

private const val CHAPTER_LIMIT = 4 * 1024 * 1024

fun readChapterParagraphs(file: File): List<String> {
    require(file.isFile) { "章节文件缺失" }
    require(file.length() <= CHAPTER_LIMIT) { "章节文件超过 4 MB" }
    val bytes = file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        val output = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= CHAPTER_LIMIT) { "章节文件超过 4 MB" }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    return replyParagraphs(text.removePrefix("\uFEFF")).also {
        require(it.isNotEmpty()) { "章节没有正文" }
    }
}

fun replyParagraphs(text: String): List<String> =
    text.lineSequence().filter { it.isNotBlank() }.toList()

private val reservedLabels = setOf(
    "旁白", "系统", "提示", "说明", "备注", "注", "时间", "地点", "场景", "环境",
    "天气", "事件", "背景", "摘要", "标题", "选项", "状态", "注意"
)
private val namePattern = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N} ]*""")
private val aliasSeparators = Regex("""[·・（()）/／、|]+""")

fun matchSpeaker(
    line: String,
    cast: List<Character>,
    worldId: String,
    allowDynamic: Boolean = true
): Character? {
    val separator = line.indexOfAny(charArrayOf('：', ':'))
    if (separator < 1 || line.substring(separator + 1).isBlank()) return null
    val rawSpeaker = line.substring(0, separator).trim()
    if (rawSpeaker.isEmpty()) return null
    cast.firstOrNull { it.name == rawSpeaker }?.let { return it }
    cast.firstOrNull { it.name.substringBefore('·') == rawSpeaker }?.let { return it }
    val length = rawSpeaker.codePointCount(0, rawSpeaker.length)
    if (length >= 2) {
        cast.firstOrNull { it.id == rawSpeaker || rawSpeaker in it.name.split(aliasSeparators) }?.let { return it }
        cast.filter { it.name.startsWith(rawSpeaker) }.singleOrNull()?.let { return it }
    }
    if (!allowDynamic || length !in 1..12 || rawSpeaker in reservedLabels || !namePattern.matches(rawSpeaker)) return null
    return Character(worldId, "dyn_${rawSpeaker.hashCode().toUInt()}", rawSpeaker, "", "")
}
