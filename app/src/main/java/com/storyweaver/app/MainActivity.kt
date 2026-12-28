package com.storyweaver.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.TaskType
import com.storyweaver.app.data.World
import com.storyweaver.app.data.WorldPlayer
import com.storyweaver.app.ui.PlayerProfile
import com.storyweaver.app.data.openWeaverDb
import com.storyweaver.app.ui.FriendsScreen
import com.storyweaver.app.ui.ProfileScreen
import com.storyweaver.app.ui.StoryScreen
import com.storyweaver.app.ui.WeaverIcons
import com.storyweaver.app.ui.WorldsScreen
import com.storyweaver.app.ui.weaverPalette
import com.storyweaver.app.ui.weaverTypography

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = openWeaverDb(applicationContext)
        setContent {
            WeaverApp(db.store())
        }
    }
}

@Composable
private fun WeaverApp(store: Store) {
    val context = LocalContext.current
    val config = remember(context) { AppConfig(context) }

    var providers by remember { mutableStateOf(config.loadProviders()) }
    var taskRoutes by remember { mutableStateOf(config.loadTaskRoutes()) }
    var reading by remember { mutableStateOf(config.loadReading()) }
    var appearance by remember { mutableStateOf(config.loadAppearance()) }
    var proactive by remember { mutableStateOf(config.loadProactive()) }

    val worlds by store.worlds().collectAsState(initial = emptyList())
    var selectedWorldId by rememberSaveable { mutableStateOf(config.selectedWorldId()) }
    var activeWorld by remember { mutableStateOf<World?>(null) }

    LaunchedEffect(worlds, selectedWorldId) {
        if (activeWorld?.id != selectedWorldId) {
            activeWorld = worlds.firstOrNull { it.id == selectedWorldId }
        }
    }

    var tab by rememberSaveable { mutableIntStateOf(1) } // 0 剧情 | 1 世界 | 2 好友 | 3 我
    var pendingFriendId by remember { mutableStateOf<String?>(null) }

    val palette = weaverPalette(appearance.themeId)
    val typography = weaverTypography(reading)

    val storyEndpoint = remember(providers, taskRoutes) { config.resolveEndpoint(TaskType.STORY, providers, taskRoutes) }
    val stateEndpoint = remember(providers, taskRoutes) { config.resolveEndpoint(TaskType.STATE, providers, taskRoutes) }
    val friendEndpoint = remember(providers, taskRoutes) { config.resolveEndpoint(TaskType.FRIEND, providers, taskRoutes) }

    var player by remember(activeWorld?.id) { mutableStateOf(activeWorld?.let { config.player(it.id) } ?: WorldPlayer()) }
    var profileOpen by rememberSaveable(selectedWorldId) { mutableStateOf(false) }
    var inPrivateChat by remember(activeWorld?.id) { mutableStateOf(false) }
    val showBottomBar = (tab != 0 || activeWorld == null) && !(tab == 2 && inPrivateChat)

    MaterialTheme(
        colorScheme = palette.colorScheme,
        typography = typography
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                when (tab) {
                    0 -> {
                        val w = activeWorld
                        if (w == null) {
                            WorldsScreen(
                                worlds = worlds,
                                activeWorld = null,
                                store = store,
                                config = config,
                                onSelectWorld = { world, openStory ->
                                    activeWorld = world
                                    selectedWorldId = world.id
                                    config.saveSelectedWorldId(world.id)
                                    if (openStory) tab = 0
                                },
                                onWorldDeleted = { deletedId ->
                                    if (selectedWorldId == deletedId) {
                                        selectedWorldId = ""
                                        activeWorld = null
                                        config.saveSelectedWorldId("")
                                    }
                                }
                            )
                        } else {
                            StoryScreen(
                                player = player,
                                onPlayerProfile = { profileOpen = true },
                                world = w,
                                store = store,
                                config = config,
                                palette = palette,
                                reading = reading,
                                appearance = appearance,
                                storyEndpoint = storyEndpoint,
                                stateEndpoint = stateEndpoint,
                                friendEndpoint = friendEndpoint,
                                onBack = { tab = 1 },
                                onOpenFriendChat = { charId ->
                                    pendingFriendId = charId
                                    tab = 2
                                }
                            )
                        }
                    }

                    1 -> WorldsScreen(
                        worlds = worlds,
                        activeWorld = activeWorld,
                        store = store,
                        config = config,
                        onSelectWorld = { world, openStory ->
                            activeWorld = world
                            selectedWorldId = world.id
                            config.saveSelectedWorldId(world.id)
                            if (openStory) tab = 0
                        },
                        onWorldDeleted = { deletedId ->
                            if (selectedWorldId == deletedId) {
                                selectedWorldId = ""
                                activeWorld = null
                                config.saveSelectedWorldId("")
                            }
                        }
                    )

                    2 -> FriendsScreen(
                        player = player,
                        onPlayerProfile = { profileOpen = true },
                        onChatVisibility = { inPrivateChat = it },
                        world = activeWorld,
                        store = store,
                        config = config,
                        palette = palette,
                        friendEndpoint = friendEndpoint,
                        initialCharacterId = pendingFriendId,
                        onConsumeInitialCharacter = { pendingFriendId = null }
                    )

                    3 -> ProfileScreen(
                        world = activeWorld,
                        player = player,
                        onPlayerProfile = { profileOpen = true },
                        store = store,
                        config = config,
                        providers = providers,
                        taskRoutes = taskRoutes,
                        reading = reading,
                        appearance = appearance,
                        proactive = proactive,
                        onProvidersChanged = { providers = it },
                        onRoutesChanged = { taskRoutes = it },
                        onReadingChanged = { reading = it },
                        onAppearanceChanged = { appearance = it },
                        onProactiveChanged = { proactive = it }
                    )
                }

                activeWorld?.takeIf { profileOpen }?.let { world ->
                    PlayerProfile(world, player, onClose = { profileOpen = false }) { updated ->
                        config.savePlayer(world.id, updated)
                        player = updated
                    }
                }

                // Floating capsule bottom navigation bar (hidden inside active story chat)
                if (showBottomBar) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = palette.navSurface,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .fillMaxWidth()
                    ) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                            tonalElevation = 0.dp
                        ) {
                            val navItems = listOf(
                                "剧情" to WeaverIcons.Story,
                                "世界" to WeaverIcons.Book,
                                "好友" to WeaverIcons.Friends,
                                "我" to WeaverIcons.Profile
                            )
                            navItems.forEachIndexed { idx, (label, iconVec) ->
                                NavigationBarItem(
                                    selected = tab == idx,
                                    onClick = { tab = idx },
                                    icon = {
                                        Icon(
                                            imageVector = iconVec,
                                            contentDescription = label,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
