package com.storyweaver.app.world

import org.junit.Assert.*
import org.junit.Test

class ChapterContinuationTest {
    @Test fun cutUsesTheDisplayedOrdinalEvenWhenParagraphsRepeat() {
        val original = "  第一句\r\n\r\n重复\n  转身 \r重复\n未来才发生"
        val prefix = cutReplyAt(original, 3, "重复")
        assertEquals("第一句\n重复\n转身\n重复", prefix)
        assertEquals("未来才发生", replyParagraphs(original).last())
        assertThrows(IllegalArgumentException::class.java) { cutReplyAt(original, 2, "重复") }
        assertThrows(IllegalArgumentException::class.java) { cutReplyAt(original, 5, "重复") }
        val prompt = continuationMessage("卷二/重逢", prefix, "等等")
        assertTrue(prompt.startsWith("【当前所在章节】《重逢》\n"))
        assertTrue(prompt.contains("】\n重复\n转身\n重复\n【玩家此时插话/行动】等等"))
        assertFalse(prompt.contains("第一句"))
        assertFalse(prompt.contains("未来才发生"))
    }

    @Test fun aLongClickedParagraphStaysWholeOnLaterSend() {
        val finalParagraph = "很长的末段".repeat(900) + "。"
        val prompt = continuationMessage("卷/灯下", "旧场景\n"+finalParagraph, "")
        assertTrue(prompt.contains("】\n$finalParagraph\n【玩家此时插话/行动】继续剧情"))
        assertFalse(prompt.contains("旧场景"))
        assertTrue(continuationMessage("卷/灯下", "新的角色反应", "追问").contains("新的角色反应\n【玩家此时插话/行动】追问"))
    }
}
