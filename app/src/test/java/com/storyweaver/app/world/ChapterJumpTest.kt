package com.storyweaver.app.world

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ChapterJumpTest {
    private val chapters = listOf(
        SourceChapter("第一卷", "第一章", File("ch1.txt"), true),
        SourceChapter("第一卷", "第二章", File("ch2.txt"), true),
        SourceChapter("第二卷", "第三章", File("ch3.txt"), true),
        SourceChapter("第二卷", "第四章", File("ch4.txt"), true)
    )

    @Test fun sequentialAndSameChapterJumpsStayContinuous() {
        assertFalse(isDisconnectedChapterJump("第一卷/第一章", "第一卷", "第二章", chapters))
        assertFalse(isDisconnectedChapterJump("第一卷/第二章", "第一卷", "第一章", chapters))
        assertFalse(isDisconnectedChapterJump("第一卷/第一章", "第一卷", "第一章", chapters))
        // The next chapter stays continuous even when it opens the following volume.
        assertFalse(isDisconnectedChapterJump("第一卷/第二章", "第二卷", "第三章", chapters))
    }

    @Test fun skippedCrossVolumeOrFreePlayJumpsAreDisconnected() {
        assertTrue(isDisconnectedChapterJump("第一卷/第一章", "第二卷", "第三章", chapters))
        assertTrue(isDisconnectedChapterJump("第一卷/第一章", "第二卷", "第四章", chapters))
        assertTrue(isDisconnectedChapterJump(null, "第一卷", "第一章", chapters))
        assertTrue(isDisconnectedChapterJump("", "第一卷", "第一章", chapters))
        assertTrue(isDisconnectedChapterJump("第九卷/序章", "第一卷", "第一章", chapters))
        assertTrue(isDisconnectedChapterJump("第一卷/第一章", "第三卷", "番外", chapters))
    }

    @Test fun unexpectedArrivalIsAnnouncedOnlyWhenRequested() {
        val normal = continuationMessage("第一卷/第一章", "旧原文", "我推门进去")
        assertFalse(normal.contains("突兀登场"))
        assertFalse(normal.contains("陌生人"))

        val abrupt = continuationMessage("第一卷/第一章", "旧原文", "我推门进去", unexpectedArrival = true)
        assertTrue(abrupt.contains("旧原文"))
        assertTrue(abrupt.contains("突兀登场"))
        assertTrue(abrupt.contains("突然出现"))
        assertTrue(abrupt.contains("陌生人"))
    }

    @Test fun autonomousAdvancePromptsWorldToMoveWithoutPlayer() {
        val auto = continuationMessage("第一卷/第一章", "旧原文", "", autonomousAdvance = true)
        assertTrue(auto.contains("世界自主演化"))
        assertTrue(auto.contains("不要让角色停在原地等玩家开口"))
        assertTrue(auto.contains("世界/多线视角"))
    }
}
