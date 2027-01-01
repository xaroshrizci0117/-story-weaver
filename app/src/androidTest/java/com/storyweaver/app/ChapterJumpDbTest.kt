package com.storyweaver.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.storyweaver.app.data.ARRIVAL_OUT_OF_NOWHERE
import com.storyweaver.app.data.RewrittenChapter
import com.storyweaver.app.data.StateSnapshot
import com.storyweaver.app.data.Turn
import com.storyweaver.app.data.World
import com.storyweaver.app.data.openWeaverDb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ChapterJumpDbTest {
    @Test fun consecutiveChapterJumpsSwitchHeadAndKeepArrivalOnlyOnFirstReplyRoot() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openWeaverDb(context)
        val store = db.store()
        val worldId = "jump-" + UUID.randomUUID()
        try {
            store.addWorld(World(worldId, "跳转测试", ""))

            val first = Turn(UUID.randomUUID().toString(), worldId, null, "", "第一章原文", 1)
            store.jumpToSource(null, first,
                StateSnapshot(worldId, first.id, "{}", "{}", "{}", "第一卷/第一章", ARRIVAL_OUT_OF_NOWHERE))
            assertEquals(first.id, store.head(worldId)?.turnId)

            val reply = Turn(UUID.randomUUID().toString(), worldId, first.id, "我走过去", "角色回应", 2)
            store.commitSnapshot(reply, StateSnapshot(worldId, reply.id, "{}", "{}", "{}", "第一卷/第一章"))

            // A second jump must be accepted after the story has moved on inside the first jumped chapter.
            val second = Turn(UUID.randomUUID().toString(), worldId, null, "", "第三章原文", 3)
            store.jumpToSource(reply.id, second,
                StateSnapshot(worldId, second.id, "{}", "{}", "{}", "第二卷/第三章", ARRIVAL_OUT_OF_NOWHERE))
            assertEquals(second.id, store.head(worldId)?.turnId)

            // A continuous jump (next chapter) must not mark the arrival as abrupt.
            val third = Turn(UUID.randomUUID().toString(), worldId, null, "", "第四章原文", 4)
            store.jumpToSource(second.id, third, StateSnapshot(worldId, third.id, "{}", "{}", "{}", "第二卷/第四章"))
            assertEquals(third.id, store.head(worldId)?.turnId)

            assertEquals(ARRIVAL_OUT_OF_NOWHERE, store.snapshot(worldId, first.id)?.arrival)
            assertEquals(ARRIVAL_OUT_OF_NOWHERE, store.snapshot(worldId, second.id)?.arrival)
            assertNull(store.snapshot(worldId, third.id)?.arrival)

            // The reply committed after a jump clears the marker for later turns.
            val followUp = Turn(UUID.randomUUID().toString(), worldId, third.id, "继续", "后续回应", 5)
            store.commitSnapshot(followUp, StateSnapshot(worldId, followUp.id, "{}", "{}", "{}", "第二卷/第四章"))
            assertNull(store.snapshot(worldId, followUp.id)?.arrival)
        } finally {
            store.deleteWorldCascade(worldId)
            db.close()
        }
    }

    @Test fun worldlineDivergenceStacksForwardAndInvalidatesDownstreamOnBackJump() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = openWeaverDb(context)
        val store = db.store()
        val worldId = "div-" + UUID.randomUUID()
        try {
            store.addWorld(World(worldId, "世界线测试", ""))

            // 1. Intervene in chapter 2 (index 1) and cache rewritten chapter 3 (index 2).
            store.recordDivergence(worldId, "第一卷/第二章", 1, "救下配角A", revision = 100L)
            store.upsertRewrittenChapter(
                RewrittenChapter(worldId, "第二卷/第三章", 2, "第三章·改", "改写正文", 100L, 101L)
            )
            assertNotNull(store.rewrittenChapter(worldId, "第二卷/第三章"))

            // 2. Second jump forward to chapter 3 (index 2) and intervene again: ch2 stays, ch3 added.
            store.recordDivergence(worldId, "第二卷/第三章", 2, "带走秘宝", revision = 200L)
            val upstreamForCh4 = store.upstreamDivergences(worldId, 3)
            assertEquals(2, upstreamForCh4.size)
            assertEquals("第一卷/第二章", upstreamForCh4[0].chapterKey)
            assertEquals("第二卷/第三章", upstreamForCh4[1].chapterKey)

            // 3. Jump back to chapter 1 (index 0) and intervene: everything after index 0 is invalidated.
            store.recordDivergence(worldId, "第一卷/第一章", 0, "改写开局", revision = 300L)
            assertNull(store.rewrittenChapter(worldId, "第二卷/第三章"))
            val afterBackJump = store.upstreamDivergences(worldId, 3)
            assertEquals(1, afterBackJump.size)
            assertEquals("第一卷/第一章", afterBackJump[0].chapterKey)

            // 4. Reset to canon clears all divergences and rewritten chapters.
            store.resetWorldlineToCanon(worldId)
            assertTrue(store.upstreamDivergences(worldId, 10).isEmpty())
        } finally {
            store.deleteWorldCascade(worldId)
            db.close()
        }
    }
}
