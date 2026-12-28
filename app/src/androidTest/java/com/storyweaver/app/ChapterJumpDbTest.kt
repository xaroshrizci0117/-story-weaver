package com.storyweaver.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.storyweaver.app.data.ARRIVAL_OUT_OF_NOWHERE
import com.storyweaver.app.data.StateSnapshot
import com.storyweaver.app.data.Turn
import com.storyweaver.app.data.World
import com.storyweaver.app.data.openWeaverDb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
