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
    text.lines().map { it.trim() }.filter { it.isNotBlank() }

fun cutReplyAt(reply: String, paragraphIndex: Int, clickedText: String): String {
    val paragraphs = replyParagraphs(reply)
    require(paragraphIndex in paragraphs.indices) { "段落位置已改变，请重新选择" }
    val prefix = paragraphs.subList(0, paragraphIndex + 1)
    require(prefix.last() == clickedText) { "所选段落与原文不一致，请重新选择" }
    return prefix.joinToString("\n")
}

/**
 * A chapter jump counts as disconnected when the target does not continue the chapter the
 * player is currently in. Sequential neighbours (even across a volume boundary) stay continuous;
 * jumping from free play, skipping chapters or landing on an unknown chapter is disconnected.
 */
fun isDisconnectedChapterJump(
    currentChapter: String?,
    targetVolume: String,
    targetTitle: String,
    chapters: List<SourceChapter>
): Boolean {
    if (currentChapter.isNullOrBlank()) return true
    val currentIndex = chapters.indexOfFirst { "${it.volume}/${it.title}" == currentChapter }
    val targetIndex = chapters.indexOfFirst { it.volume == targetVolume && it.title == targetTitle }
    if (currentIndex < 0 || targetIndex < 0) return true
    if (currentIndex == targetIndex) return false
    return kotlin.math.abs(targetIndex - currentIndex) > 1
}

fun continuationMessage(
    sourceChapter: String?,
    parentReply: String,
    action: String,
    unexpectedArrival: Boolean = false,
    autonomousAdvance: Boolean = false
): String {
    val recent = replyParagraphs(parentReply).takeLast(3)
    if (recent.isEmpty()) {
        return if (autonomousAdvance || action.isBlank()) {
            "继续剧情（世界自主演化：角色按各自目标与原著脉络自行行动，不要等待玩家发言或围着玩家转；若玩家不在主线现场，可采用世界/多线视角推进剧情。）"
        } else action
    }
    // The clicked paragraph is always complete, even when it alone exceeds the history budget.
    var start = recent.lastIndex
    var length = recent.last().length
    while (start > 0 && length + 1 + recent[start - 1].length <= 3500) {
        start--
        length += 1 + recent[start].length
    }
    return buildString {
        appendLine("【当前所在章节】《${sourceChapter?.substringAfter('/') ?: "自由剧情"}》")
        appendLine("【刚刚发生的原文（请严格紧接此处继续）】")
        appendLine(recent.subList(start, recent.size).joinToString("\n"))
        appendLine("【玩家此时插话/行动】${action.ifBlank { "继续剧情" }}")
        append("必须紧接【刚刚发生的原文】最后一句现场继续演绎角色反应与后续剧情；绝不要重复已写过的段落，绝不要跳回其他章节、开篇或之前的日期。世界设定仅作人物与背景参考，当前场景一律以上述原文为准。")
        if (unexpectedArrival) {
            append("【突兀登场】玩家是毫无征兆突然出现在此场景的陌生人，之前并未在场：本轮必须先写出旁白与在场角色对这个突然出现之人的错愕、惊讶、警惕或质询，不要把玩家当成熟人，不要直接称呼玩家昵称，也不要替玩家解释来历；只限本轮，之后可自然发展。")
        }
        if (autonomousAdvance || action.isBlank()) {
            append("【世界自主演化】玩家此刻保持沉默、旁观或已脱离主线现场：不要让角色停在原地等玩家开口，也不要强行把焦点或话题拉回玩家。请让角色按自身目标、性格与原著因果自行行动、对话或离开；若玩家不在主线现场，请采用世界/多线视角并行推进另一边正在发生的剧情。")
        }
    }
}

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
