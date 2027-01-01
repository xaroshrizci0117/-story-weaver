package com.storyweaver.app.world

import com.storyweaver.app.data.Character
import com.storyweaver.app.data.RewrittenChapterMeta
import com.storyweaver.app.data.TimelineDivergence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChapterRewriterTest {
    private val chapters = listOf(
        SourceChapter("第一卷", "第一章", File("ch1.txt"), true),
        SourceChapter("第一卷", "第二章", File("ch2.txt"), true),
        SourceChapter("第二卷", "第三章", File("ch3.txt"), true),
        SourceChapter("第二卷", "第四章", File("ch4.txt"), true)
    )

    @Test fun chapterStateTracksUpstreamDivergenceAndStaleRewrites() {
        val divCh2 = TimelineDivergence("w1", "第一卷/第二章", 1, "玩家提前救下了配角A", 100L, 100L)
        assertEquals(ChapterTimelineState.ORIGINAL, resolveChapterTimelineState(0, listOf(divCh2), null))
        assertEquals(ChapterTimelineState.ORIGINAL, resolveChapterTimelineState(1, listOf(divCh2), null))
        assertEquals(ChapterTimelineState.AFFECTED, resolveChapterTimelineState(2, listOf(divCh2), null))
        assertEquals(ChapterTimelineState.AFFECTED, resolveChapterTimelineState(3, listOf(divCh2), null))

        val freshMeta = RewrittenChapterMeta("w1", "第二卷/第三章", 2, "第三章·幸存者", 100L, 101L)
        assertEquals(ChapterTimelineState.REWRITTEN, resolveChapterTimelineState(2, listOf(divCh2), freshMeta))

        // A newer upstream divergence (e.g. second intervention in ch1 or updated ch2) marks ch3 stale again.
        val newerDivCh1 = TimelineDivergence("w1", "第一卷/第一章", 0, "玩家改写了开局相遇", 200L, 200L)
        assertEquals(ChapterTimelineState.AFFECTED, resolveChapterTimelineState(2, listOf(newerDivCh1), freshMeta))
    }

    @Test fun parseRewrittenChapterOutputHandlesTitlePrefixAndFallback() {
        val raw = "【章节标题】《改写后的第三章》\n\n旁白开场。\n主角：「没想到你还活着。」"
        val (title, body) = parseRewrittenChapterOutput(raw, "第三章")
        assertEquals("改写后的第三章", title)
        assertEquals("旁白开场。\n主角：「没想到你还活着。」", body)

        val fenced = "```text\n章节标题：命运分岔\n正文第一段。\n```"
        val (fTitle, fBody) = parseRewrittenChapterOutput(fenced, "第三章")
        assertEquals("命运分岔", fTitle)
        assertEquals("正文第一段。", fBody)

        val noHeader = "直接输出的正文第一段。\n第二段。"
        val (fallbackTitle, fallbackBody) = parseRewrittenChapterOutput(noHeader, "原著第三章")
        assertEquals("原著第三章", fallbackTitle)
        assertEquals("直接输出的正文第一段。\n第二段。", fallbackBody)
    }

    @Test fun splitChapterPreservesAllParagraphsAcrossChunks() {
        val paragraphs = listOf("a".repeat(50), "b".repeat(50), "c".repeat(50))
        val single = splitChapterForRewrite(paragraphs, maxChunkChars = 200)
        assertEquals(1, single.size)
        assertEquals(paragraphs, single.first())

        val multi = splitChapterForRewrite(paragraphs, maxChunkChars = 80)
        assertEquals(3, multi.size)
        assertEquals(paragraphs, multi.flatten())
    }

    @Test fun rewriteMessagesKeepCanonConstraintAndChronologicalDivergences() {
        val divs = listOf(
            TimelineDivergence("w1", "第二卷/第三章", 2, "第二次穿越阻止了决斗", 200L, 200L),
            TimelineDivergence("w1", "第一卷/第一章", 0, "第一次穿越拿走了钥匙", 100L, 100L)
        )
        val messages = buildChapterRewriteMessages(
            worldName = "测试世界",
            worldSetting = "奇幻背景",
            cast = listOf(Character("w1", "c1", "艾莉", "冷静", "")),
            chapter = chapters[3],
            originalChunkText = "原著第四章正文。",
            upstreamDivergences = divs,
            styleHint = "自动贴合原著的叙事语气与节奏。"
        )
        val systemText = messages.getJSONObject(0).getString("content")
        val userText = messages.getJSONObject(1).getString("content")
        assertTrue(systemText.contains("总体贴合原著"))
        assertTrue(systemText.contains("【章节标题】"))
        assertTrue(userText.contains("原著第四章正文。"))
        // Chronological order: ch1 before ch3
        assertTrue(userText.indexOf("第一次穿越拿走了钥匙") < userText.indexOf("第二次穿越阻止了决斗"))
        assertTrue(systemText.contains("活世界肌理要求"))
    }

    @Test fun livingWorldProtocolContainsAllCoreSections() {
        assertTrue(LIVING_WORLD_PROTOCOL.contains("拒绝真空玻璃罩"))
        assertTrue(LIVING_WORLD_PROTOCOL.contains("群像去工具人化"))
        assertTrue(LIVING_WORLD_PROTOCOL.contains("不抢戏、不模板"))
        assertTrue(LIVING_WORLD_PROTOCOL.contains("拒绝无菌真空室"))
    }

    @Test fun capChapterParagraphsBoundsLongChapters() {
        val longChapter = (1..30).map { idx -> "第${idx}段：" + "文".repeat(1000) }
        val capped = capChapterParagraphsForRewrite(longChapter, maxTotalChars = 9000)
        assertTrue(capped.size < longChapter.size)
        assertEquals(longChapter.first(), capped.first())
        assertEquals(longChapter.last(), capped.last())
        assertTrue(capped.sumOf { it.length } <= 10500)
    }
}
