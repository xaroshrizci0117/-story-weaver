package com.storyweaver.app

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.storyweaver.app.data.*
import com.storyweaver.app.data.Character
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerChatTest {
    @get:Rule val ui = createEmptyComposeRule()

    private fun waitForText(text: String) {
        ui.waitUntil(10000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun profileAndPrivateChatUseTheActiveWorldAndKeepComposerAccessible() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(context)
        val db = openWeaverDb(context)
        val id = UUID.randomUUID().toString()
        val world = World(id, "测试世界$id", "")
        val friend = Character(id, "friend", "测试好友", "", "")
        val previousWorld = config.selectedWorldId()
        val turn = Turn(UUID.randomUUID().toString(), id, null, "测试行动", "在车站等候。", 1)
        val prefs = context.getSharedPreferences("model_config", Context.MODE_PRIVATE)
        try {
            runBlocking {
                val store = db.store()
                store.importWorld(world, listOf(friend))
                store.commitSnapshot(turn, StateSnapshot(id, turn.id, "{}", """{"friend":{"friend":true}}""", "{}", null))
                store.addFriendMessage(FriendMessage(UUID.randomUUID().toString(), id, turn.id, friend.id,
                    "user", "测试私信", false, true, 2))
            }
            config.savePlayer(id, WorldPlayer("原昵称"))
            config.saveSelectedWorldId(id)
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForText(world.name)
                ui.onNodeWithText(world.name).performClick()
                waitForText("原昵称")
                ui.onNodeWithText("原昵称").performClick()
                ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("新昵称")
                ui.onNodeWithText("保存").performClick()
                ui.waitUntil(10000) { config.player(id).nickname == "新昵称" }
                assertEquals("玩家", config.player("$id-other").nickname)
                ui.onNodeWithContentDescription("返回").performClick()
                ui.onNode(hasText("好友") and hasClickAction()).performClick()
                waitForText(friend.name)
                ui.onNodeWithText(friend.name).performClick()
                waitForText("测试私信")
                ui.onNodeWithText("剧情").assertDoesNotExist()
                ui.onNodeWithText("新昵称").assertIsDisplayed()
                val field = ui.onNode(hasSetTextAction())
                field.performClick()
                field.performTextInput("回复")
                ui.onNodeWithContentDescription("发送").assertIsDisplayed()
                assertTrue(ui.onNodeWithText("测试私信").getUnclippedBoundsInRoot().bottom <= field.getUnclippedBoundsInRoot().top)
                ui.onNodeWithContentDescription("返回").performClick()
                waitForText("剧情")
            }
        } finally {
            runBlocking { db.store().deleteWorldCascade(id) }
            db.close()
            config.saveSelectedWorldId(previousWorld)
            prefs.edit().remove("player_name_$id").remove("player_avatar_$id").commit()
        }
    }
}
