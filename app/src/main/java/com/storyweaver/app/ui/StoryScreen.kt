package com.storyweaver.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.storyweaver.app.data.AppConfig
import com.storyweaver.app.data.AppearanceSettings
import com.storyweaver.app.data.ARRIVAL_OUT_OF_NOWHERE
import com.storyweaver.app.data.Character
import com.storyweaver.app.data.FriendMessage
import com.storyweaver.app.data.ReadingSettings
import com.storyweaver.app.data.ResolvedEndpoint
import com.storyweaver.app.data.StateSnapshot
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.TaskType
import com.storyweaver.app.data.Turn
import com.storyweaver.app.data.World
import com.storyweaver.app.data.WorldPlayer
import com.storyweaver.app.data.branchPath
import com.storyweaver.app.network.UsageMetrics
import com.storyweaver.app.network.WeaverApi
import com.storyweaver.app.network.recordUsage
import com.storyweaver.app.network.stripJsonFence
import com.storyweaver.app.world.continuationMessage
import com.storyweaver.app.world.cutReplyAt
import com.storyweaver.app.world.isDisconnectedChapterJump
import com.storyweaver.app.world.matchSpeaker
import com.storyweaver.app.world.readChapterParagraphs
import com.storyweaver.app.world.replyParagraphs
import com.storyweaver.app.world.BackgroundIndex
import com.storyweaver.app.world.loadBackgroundIndex
import com.storyweaver.app.world.SourceChapter
import com.storyweaver.app.world.loadChapterIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private data class ParagraphSelection(val turn: Turn, val index: Int, val text: String)

@Composable
fun StoryScreen(
    player: WorldPlayer,
    onPlayerProfile: () -> Unit,
    world: World,
    store: Store,
    config: AppConfig,
    palette: WeaverPalette,
    reading: ReadingSettings,
    appearance: AppearanceSettings,
    storyEndpoint: ResolvedEndpoint?,
    stateEndpoint: ResolvedEndpoint?,
    friendEndpoint: ResolvedEndpoint?,
    onBack: () -> Unit,
    onOpenFriendChat: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val cast by remember(world.id) { store.characters(world.id) }.collectAsState(initial = emptyList())
    val turns by remember(world.id) { store.turns(world.id) }.collectAsState(initial = emptyList())
    val head by remember(world.id) { store.observeHead(world.id) }.collectAsState(initial = null)
    val allFriendMsgs by remember(world.id) { store.observeFriendMessages(world.id) }.collectAsState(initial = emptyList())

    val path = remember(turns, head?.turnId) {
        branchPath(turns, head?.turnId, { it.id }, { it.parent })
    }
    val chapters = remember(world.id) { loadChapterIndex(context, world.id) }
    val worldBg = remember(world.id, appearance.globalBgPath) {
        config.worldBgPath(world.id).ifBlank { appearance.globalBgPath }
    }

    var input by remember(world.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var generation by remember { mutableStateOf<Job?>(null) }
    var preview by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    var chapterOpen by remember(world.id) { mutableStateOf(false) }
    var chapterQuery by remember(world.id) { mutableStateOf("") }
    var expandedVolumes by remember(world.id) { mutableStateOf<Set<String>>(emptySet()) }
    val currentSnapshot by remember(world.id) { store.observeCurrentSnapshot(world.id) }.collectAsState(initial = null)
    val sourceChapter = currentSnapshot?.takeIf { it.turnId == head?.turnId }?.sourceChapter
    var profile by remember(world.id) { mutableStateOf<Character?>(null) }
    var selection by remember(world.id) { mutableStateOf<ParagraphSelection?>(null) }
    var interruptAt by remember(world.id) { mutableStateOf<ParagraphSelection?>(null) }
    var readingPosition by remember(world.id) { mutableStateOf(config.readingPosition(world.id)) }
    var scrollTarget by remember(world.id) { mutableStateOf<Pair<String, Int>?>(null) }

    var showBranches by remember(world.id) { mutableStateOf(false) }
    var searchOpen by remember(world.id) { mutableStateOf(false) }
    var query by remember(world.id) { mutableStateOf("") }
    var onlyMarked by remember(world.id) { mutableStateOf(false) }
    var marked by remember(world.id) { mutableStateOf(config.bookmarks(world.id)) }
    var editTarget by remember(world.id) { mutableStateOf<Turn?>(null) }
    var editText by remember(world.id) { mutableStateOf("") }
    var directorOpen by remember(world.id) { mutableStateOf(false) }

    var proactiveBanner by remember(world.id) { mutableStateOf<Pair<Character, FriendMessage>?>(null) }

    fun triggerTurnGeneration(
        parentId: String?, playerAction: String, clearInputOnSuccess: Boolean,
        committedParent: Turn? = null
    ) {
        val ep = storyEndpoint
        if (ep == null) {
            status = "请先在「我」中配置至少一个可用服务商与模型"
            return
        }
        val stateEp = stateEndpoint ?: ep
        busy = true
        preview = ""
        status = ""
        generation = scope.launch {
            try {
                check(store.head(world.id)?.turnId == parentId) { "剧情分支已改变，请重新发送" }
                val previous = parentId?.let { store.snapshot(world.id, it) }
                val abruptArrival = previous?.arrival == ARRIVAL_OUT_OF_NOWHERE
                val parent = parentId?.let { id ->
                    committedParent?.takeIf { it.id == id } ?: turns.firstOrNull { it.id == id }
                        ?: requireNotNull(store.turns(world.id).first().firstOrNull { it.id == id })
                }
                val history = mutableListOf<Turn>()
                var cursor = parentId
                val historyLimit = if (previous?.sourceChapter != null) 4 else 20
                while (cursor != null && history.size < historyLimit) {
                    val t = store.historyTurn(world.id, cursor) ?: break
                    history.add(t)
                    cursor = t.parent
                }
                val currentCast = store.characters(world.id).first()
                val personas = currentCast.joinToString("\n\n") { c -> "${c.name}\n${c.persona.take(400)}" }
                val lengthHint = when (reading.responseLength) {
                    "short" -> "回复篇幅精简（约150-300字）。"
                    "long" -> "回复篇幅详尽（约700-1100字），注重画面与细节。"
                    else -> "回复篇幅适中（约350-600字）。"
                }
                val styleHint = when (reading.narrativeStyle) {
                    "light" -> "使用轻快有画面感的日系轻小说文风。"
                    "formal" -> "使用克制凝练的正式小说叙事文风。"
                    else -> "自动贴合原著的叙事语气与节奏。"
                }
                val systemContent = buildString {
                    if (abruptArrival) {
                        appendLine("玩家资料中的昵称仅供系统识别，在场角色此时并不知晓，除非玩家在本次行动中自报姓名。")
                    } else {
                        appendLine(player.addressInstruction())
                    }
                    appendLine("你是小说世界旁白与NPC。保持人物设定与因果，绝不替玩家行动或决定台词。")
                    appendLine("无论原著角色还是新增原创角色，发言必须单独一行，使用「角色姓名：动作与台词」格式。台词放进引号内，动作神态放在引号外。纯旁白另起一行，不要加角色名或冒号。")
                    previous?.sourceChapter?.let { source ->
                        appendLine("【当前所在原著章节】《${source.substringAfter('/')}》")
                        appendLine("卷章：$source。严格承接最后一段之后的时间、地点和在场人物。严禁跳回其他章节或之前的日期。")
                    }
                    if (abruptArrival) {
                        appendLine("【本轮特殊情况：玩家凭空出现】")
                        appendLine("玩家不是本场景原有角色，而是毫无征兆地突然出现在当前地点的陌生人；在场角色没有看到玩家靠近，也没有人引荐。")
                        appendLine("本轮回复必须让旁白与在场角色明显表现出惊讶、错愕、警惕或疑惑：先注意到这个莫名其妙出现的人，再追问其身份、来意或如何进入此处。")
                        appendLine("禁止把玩家当作熟人自然搭话；除非玩家在本次行动中已自报姓名，否则禁止直接称呼玩家昵称或表现出早已认识玩家；禁止替玩家解释或合理化其出现方式。此要求仅限本轮，本轮之后剧情可自然发展。")
                    }
                    appendLine(styleHint)
                    appendLine(lengthHint)
                    if (previous?.sourceChapter == null && world.setting.isNotBlank()) {
                        appendLine("世界设定：\n${world.setting.take(2000)}")
                    }
                    if (personas.isNotBlank()) {
                        appendLine("角色设定：\n${personas.take(3500)}")
                    }
                }

                val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", systemContent))
                history.reversed().forEach { t ->
                    if (t.player.isNotBlank()) {
                        msgs.put(JSONObject().put("role", "user").put("content", t.player))
                    }
                    msgs.put(JSONObject().put("role", "assistant").put("content", t.reply))
                }
                val finalAction = withContext(Dispatchers.Default) {
                    continuationMessage(previous?.sourceChapter, parent?.reply.orEmpty(), playerAction, abruptArrival)
                }
                msgs.put(JSONObject().put("role", "user").put("content", finalAction))

                if (previous != null) {
                    val sys = msgs.getJSONObject(0)
                    sys.put(
                        "content",
                        sys.getString("content") +
                            "\n当前玩家状态：${previous.playerJson}" +
                            "\n当前NPC状态：${previous.npcJson}" +
                            "\n当前世界状态：${previous.worldJson}"
                    )
                }

                val streamRes = WeaverApi(ep.provider).stream(ep.model, msgs) { delta ->
                    preview += delta
                }
                recordUsage(store, ep, TaskType.STORY, streamRes.usage, true)
                coroutineContext.ensureActive()

                val statePrompt = JSONArray()
                    .put(
                        JSONObject().put("role", "system").put(
                            "content",
                            "提取本轮结束时的完整状态，返回纯JSON对象，包含 player、npc、world 三个对象。" +
                                "保留已有事实，只有剧情明确改变才更新，不编造未知属性。" +
                                "npc以角色姓名为键，只有明确互相同意添加好友或交换联系方式时才设置 friend=true，普通相遇不是好友。"
                        )
                    )
                    .put(
                        JSONObject().put("role", "user").put(
                            "content",
                            JSONObject()
                                .put("previousPlayer", runCatching { JSONObject(previous?.playerJson ?: "{}") }.getOrDefault(JSONObject()))
                                .put("previousNpc", runCatching { JSONObject(previous?.npcJson ?: "{}") }.getOrDefault(JSONObject()))
                                .put("previousWorld", runCatching { JSONObject(previous?.worldJson ?: "{}") }.getOrDefault(JSONObject()))
                                .put("action", playerAction)
                                .put("reply", streamRes.content)
                                .toString()
                        )
                    )

                val stateRes = runCatching {
                    val r = WeaverApi(stateEp.provider).chat(stateEp.model, statePrompt, temperature = 0.2)
                    recordUsage(store, stateEp, TaskType.STATE, r.usage, true)
                    JSONObject(stripJsonFence(r.content))
                }.getOrElse {
                    // Graceful fallback: keep previous state snapshot rather than losing the generated turn
                    JSONObject()
                        .put("player", runCatching { JSONObject(previous?.playerJson ?: "{}") }.getOrDefault(JSONObject()))
                        .put("npc", runCatching { JSONObject(previous?.npcJson ?: "{}") }.getOrDefault(JSONObject()))
                        .put("world", runCatching { JSONObject(previous?.worldJson ?: "{}") }.getOrDefault(JSONObject()))
                }

                val turn = Turn(
                    id = UUID.randomUUID().toString(),
                    worldId = world.id,
                    parent = parentId,
                    player = playerAction,
                    reply = streamRes.content,
                    created = System.currentTimeMillis()
                )
                coroutineContext.ensureActive()
                val newNpcJson = stateRes.optJSONObject("npc")?.toString() ?: (previous?.npcJson ?: "{}")
                store.commitSnapshot(
                    turn,
                    StateSnapshot(
                        worldId = world.id,
                        turnId = turn.id,
                        playerJson = stateRes.optJSONObject("player")?.toString() ?: (previous?.playerJson ?: "{}"),
                        npcJson = newNpcJson,
                        worldJson = stateRes.optJSONObject("world")?.toString() ?: (previous?.worldJson ?: "{}"),
                        sourceChapter = previous?.sourceChapter
                    )
                )
                if (clearInputOnSuccess && input == playerAction) {
                    input = ""
                }

                // In-play NPC proactive message check (never runs in background)
                val updatedLineage = history.reversed() + turn
                val proactive = maybeTriggerProactiveMessage(
                    world = world,
                    nodeId = turn.id,
                    lineage = updatedLineage,
                    cast = currentCast,
                    npcJson = newNpcJson,
                    allFriendMessages = allFriendMsgs,
                    endpoint = friendEndpoint ?: storyEndpoint,
                    config = config,
                    store = store
                )
                if (proactive != null) {
                    proactiveBanner = proactive
                }
            } catch (e: CancellationException) {
                status = "已停止生成"
            } catch (e: Exception) {
                recordUsage(store, ep, TaskType.STORY, UsageMetrics(), false, e.message ?: "请求失败")
                status = e.message ?: "请求失败"
            } finally {
                busy = false
                preview = ""
                generation = null
            }
        }
    }

    fun cutAtRow(row: ParagraphSelection, action: String? = null) {
        if (busy) return
        val expectedHead = head?.turnId
        busy = true
        status = ""
        scope.launch {
            try {
                val cutTurn = withContext(Dispatchers.Default) {
                    row.turn.copy(
                        id = UUID.randomUUID().toString(), created = System.currentTimeMillis(),
                        reply = cutReplyAt(row.turn.reply, row.index, row.text)
                    )
                }
                // Inserts a sibling, its inherited snapshot and the new Head in one Room transaction.
                store.forkParagraph(expectedHead, row.turn.id, cutTurn)
                val position = cutTurn.id to row.index
                config.saveReadingPosition(world.id, cutTurn.id, row.index)
                readingPosition = position
                scrollTarget = position
                searchOpen = false
                onlyMarked = false
                if (action == null) busy = false
                else triggerTurnGeneration(cutTurn.id, action, clearInputOnSuccess = false, committedParent = cutTurn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "截取段落失败"
                busy = false
            }
        }
    }

    fun openChapter(chapter: SourceChapter) {
        if (busy) return
        val expectedHead = head?.turnId
        busy = true
        status = ""
        chapterOpen = false
        scope.launch {
            try {
                val reply = withContext(Dispatchers.IO) { readChapterParagraphs(chapter.file).joinToString("\n") }
                val previous = expectedHead?.let { store.snapshot(world.id, it) }
                val disconnected = isDisconnectedChapterJump(
                    previous?.sourceChapter, chapter.volume, chapter.title, chapters
                )
                val root = Turn(UUID.randomUUID().toString(), world.id, null, "", reply, System.currentTimeMillis())
                store.jumpToSource(expectedHead, root, StateSnapshot(world.id, root.id,
                    previous?.playerJson ?: "{}", "{}", "{}", "${chapter.volume}/${chapter.title}",
                    arrival = if (disconnected) ARRIVAL_OUT_OF_NOWHERE else null))
                scrollTarget = root.id to 0
                searchOpen = false
                onlyMarked = false
            } catch (e: Exception) {
                status = e.message ?: "章节读取失败"
            } finally {
                busy = false
            }
        }
    }

    fun regenerate(turn: Turn, action: String) {
        if (busy || storyEndpoint == null) return
        busy = true
        scope.launch {
            try {
                val localRoot = turn.parent == null && turn.player.isEmpty() &&
                    store.snapshot(world.id, turn.id)?.sourceChapter != null
                val parent = if (localRoot) turn.id else turn.parent
                store.checkout(world.id, parent)
                onlyMarked = false
                searchOpen = false
                triggerTurnGeneration(parent, action, clearInputOnSuccess = false)
            } catch (e: Exception) {
                status = e.message ?: "切换分支失败"
                busy = false
            }
        }
    }

    val visible = remember(turns, path, onlyMarked, searchOpen, query, marked) {
        if (onlyMarked || (searchOpen && query.isNotBlank())) {
            turns.filter { t ->
                (!onlyMarked || t.id in marked) &&
                    (!searchOpen || query.isBlank() || t.player.contains(query, true) || t.reply.contains(query, true))
            }
        } else {
            path
        }
    }

    val groups = remember(visible) { visible.map { it to replyParagraphs(it.reply).ifEmpty { listOf("") } } }
    val totalRows = remember(groups) { groups.sumOf { it.second.size } }
    val listState = rememberLazyListState()
    var scrubbing by remember { mutableStateOf(false) }
    val backgrounds by produceState(BackgroundIndex(), world.id) {
        value = withContext(Dispatchers.IO) { loadBackgroundIndex(context, world.id) }
    }
    val boundScene = backgrounds.chapters[sourceChapter]
    var lastScene by remember(world.id) { mutableStateOf<Pair<String, String>?>(null) }
    val inheritedScene = lastScene?.takeIf { hit -> path.any { it.id == hit.first } }?.second
    val bgPath = backgrounds.resolve(sourceChapter, inheritedScene, worldBg, appearance.autoStoryBackground)

    LaunchedEffect(world.id, head?.turnId, groups, backgrounds, boundScene, appearance.autoStoryBackground) {
        val node = head?.turnId ?: return@LaunchedEffect
        if (!appearance.autoStoryBackground || boundScene != null || backgrounds.images.isEmpty()) return@LaunchedEffect
        // Resolve stable item keys, so an old layout pass cannot supply another branch's text.
        val paragraphsByTurn = groups.associate { it.first.id to it.second }
        snapshotFlow {
            val items = listState.layoutInfo.visibleItemsInfo
            val lines = items.takeLast(3).mapNotNull { info ->
                val key = info.key as? String ?: return@mapNotNull null
                val index = key.substringAfterLast(':').toIntOrNull() ?: return@mapNotNull null
                paragraphsByTurn[key.substringBeforeLast(':')]?.getOrNull(index)
            }
            lines to if (items.lastOrNull()?.key == "stream-preview") preview else ""
        }.collectLatest { (lines, stream) ->
            val hit = withContext(Dispatchers.Default) {
                backgrounds.match((lines + replyParagraphs(stream)).takeLast(3))
            }
            if (hit != null) lastScene = node to hit
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        key(world.id) { BackgroundLayer(bgPath, appearance) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar (clean Suzu Lives style)
            Surface(
                color = palette.navSurface,
                shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().statusBarsPadding()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(enabled = !busy, onClick = onBack) {
                            Icon(WeaverIcons.Back, contentDescription = "返回")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                world.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                (sourceChapter?.let { "《${it.substringAfter('/')}》 · " } ?: "") +
                                    "节点 ${path.size}/${turns.size}",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(enabled = !busy, onClick = { chapterOpen = true }) {
                            Icon(WeaverIcons.Book, contentDescription = "原著章节", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { showBranches = !showBranches }) {
                            Icon(WeaverIcons.Timeline, contentDescription = "时间线", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { searchOpen = !searchOpen }) {
                            Icon(WeaverIcons.Search, contentDescription = "搜索", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onlyMarked = !onlyMarked }) {
                            Icon(
                                if (onlyMarked) WeaverIcons.BookmarkFilled else WeaverIcons.BookmarkOutline,
                                contentDescription = "书签",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(enabled = !busy, onClick = { directorOpen = true }) {
                            Icon(WeaverIcons.Sliders, contentDescription = "导演控制台", modifier = Modifier.size(20.dp))
                        }
                    }

                    AnimatedVisibility(visible = searchOpen) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("搜索历史剧情…") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    AnimatedVisibility(visible = showBranches) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch { store.checkout(world.id, null) }
                            }) { Text("起点") }
                            turns.forEachIndexed { idx, t ->
                                val isCurrent = t.id == head?.turnId
                                TextButton(
                                    enabled = !busy,
                                    onClick = { scope.launch { store.checkout(world.id, t.id) } }
                                ) {
                                    Text(
                                        "#${idx + 1} ${t.player.take(8).ifBlank { "继续" }}",
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Proactive NPC Message Toast Banner
            AnimatedVisibility(visible = proactiveBanner != null, enter = fadeIn(), exit = fadeOut()) {
                proactiveBanner?.let { (ch, msg) ->
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(16.dp),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clickable {
                                proactiveBanner = null
                                onOpenFriendChat(ch.id)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(WeaverIcons.Bell, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${ch.name} 发来私信",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    msg.content,
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = { proactiveBanner = null }) {
                                Text("忽略", color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
                            }
                        }
                    }
                }
            }

            // Story Messages List
            var lastDisplayedHead by remember(world.id) { mutableStateOf<String?>(null) }
            LaunchedEffect(world.id, head?.turnId, groups, scrollTarget, preview, onlyMarked, searchOpen, scrubbing) {
                val current = head?.turnId
                if (scrubbing || onlyMarked || searchOpen || current == null || groups.lastOrNull()?.first?.id != current) return@LaunchedEffect
                val target = scrollTarget
                // Room emits the head and the turn list independently.
                if (target != null && groups.none { it.first.id == target.first }) return@LaunchedEffect
                if (target == null && lastDisplayedHead == current && preview.isEmpty()) return@LaunchedEffect
                when {
                    target == null && preview.isNotEmpty() -> listState.scrollToItem(totalRows)
                    target != null -> {
                        val group = groups.indexOfFirst { it.first.id == target.first }
                        if (group >= 0) {
                            val start = groups.take(group).sumOf { it.second.size }
                            listState.scrollToItem(start + target.second.coerceIn(groups[group].second.indices))
                        }
                    }
                    // Entering the world (or a freshly committed turn) always lands on the newest dialogue,
                    // never on the saved fork point at the start of a changed branch.
                    totalRows > 0 -> listState.scrollToItem(totalRows - 1)
                }
                lastDisplayedHead = current
                if (target != null) scrollTarget = null
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (visible.isEmpty() && preview.isEmpty()) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = palette.bubbleBg)
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("故事即将开始", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "你可以直接输入行动开场、点击下方「继续」，或打开右上角「原著章节」穿梭到指定章节。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    groups.forEach { (t, paragraphs) ->
                        items(paragraphs.size, key = { index -> "${t.id}:$index" }) { index ->
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Player message bubble
                                if (index == 0 && t.player.isNotBlank()) {
                                    PlayerMessage(player, t.player, palette, onPlayerProfile, Modifier.padding(end = 16.dp))
                                }

                                StoryParagraph(
                                    text = paragraphs[index], cast = cast, worldId = world.id,
                                    config = config, reading = reading, palette = palette,
                                    marked = readingPosition == (t.id to index),
                                    onProfile = { if (!busy) profile = it },
                                    onSelect = { if (!busy) selection = ParagraphSelection(t, index, paragraphs[index]) }
                                )
                                // Subtle per-turn action bar (Bookmark / One-tap Regenerate / Edit / Locate)
                                if (index == paragraphs.lastIndex) Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        modifier = Modifier.size(32.dp),
                                        onClick = {
                                            val next = if (t.id in marked) marked - t.id else marked + t.id
                                            runCatching {
                                                config.saveBookmarks(world.id, next)
                                                marked = next
                                            }.onFailure { status = "书签保存失败" }
                                        }
                                    ) {
                                        Icon(
                                            if (t.id in marked) WeaverIcons.BookmarkFilled else WeaverIcons.BookmarkOutline,
                                            contentDescription = "收藏",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = !busy && storyEndpoint != null,
                                        modifier = Modifier.size(32.dp),
                                        onClick = {
                                            regenerate(t, t.player)
                                        }
                                    ) {
                                        Icon(
                                            WeaverIcons.Refresh,
                                            contentDescription = "一键重新生成",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    IconButton(
                                        enabled = !busy && storyEndpoint != null,
                                        modifier = Modifier.size(32.dp),
                                        onClick = {
                                            editTarget = t
                                            editText = t.player
                                        }
                                    ) {
                                        Icon(
                                            WeaverIcons.Edit,
                                            contentDescription = "编辑",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    if (path.none { it.id == t.id }) {
                                        TextButton(enabled = !busy, onClick = {
                                            scope.launch {
                                                store.checkout(world.id, t.id)
                                                onlyMarked = false
                                                searchOpen = false
                                            }
                                        }) { Text("定位到此分支") }
                                    }
                                }
                            }
                        }
                    }

                    // Live streaming preview
                    if (preview.isNotEmpty()) {
                        item(key = "stream-preview") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = palette.bubbleBg,
                                shadowElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = formatMixedDialogue(
                                        preview,
                                        palette.dialogueColor,
                                        palette.actionColor,
                                        reading.showInnerThought
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }
                }
                ParagraphScrubber(listState, totalRows, Modifier.align(Alignment.CenterEnd)) { scrubbing = it }
            }

            if (status.isNotBlank()) {
                Text(
                    status,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // Fixed Bottom Input Bar
            Surface(
                color = palette.navSurface,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("写下行动或对白，留空点发送继续剧情…") },
                        shape = RoundedCornerShape(26.dp),
                        maxLines = 5,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = generation != null || (!busy && scrollTarget == null && storyEndpoint != null),
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.size(44.dp),
                        onClick = {
                            if (generation != null) {
                                generation?.cancel()
                            } else {
                                triggerTurnGeneration(head?.turnId, input, clearInputOnSuccess = true)
                            }
                        }
                    ) {
                        Icon(
                            if (generation != null) WeaverIcons.Stop else WeaverIcons.Send,
                            contentDescription = if (generation != null) "停止" else "发送",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    // 原著章节目录（按卷折叠）
    if (chapterOpen) {
        val filtered = chapters.filter {
            it.title.contains(chapterQuery, true) || it.volume.contains(chapterQuery, true)
        }
        val grouped = filtered.groupBy { it.volume }
        AlertDialog(
            onDismissRequest = { chapterOpen = false },
            title = { Text("原著章节目录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chapterQuery,
                        onValueChange = { chapterQuery = it },
                        label = { Text("搜索卷名或章节") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (grouped.isEmpty()) {
                        Text(
                            "世界包未提供可识别的章节索引",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        grouped.forEach { (volume, list) ->
                            val isExpanded = volume in expandedVolumes || chapterQuery.isNotBlank()
                            item(key = "vol_$volume") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clickable {
                                            expandedVolumes = if (volume in expandedVolumes) expandedVolumes - volume else expandedVolumes + volume
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${if (isExpanded) "▾" else "▸"} $volume (${list.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            if (isExpanded) {
                                items(list, key = { "${it.volume}/${it.title}/${it.file.name}" }) { chapter ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(chapter.title, style = MaterialTheme.typography.bodyMedium)
                                            if (!chapter.exists) {
                                                Text("文件缺失", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                        TextButton(
                                            enabled = !busy && chapter.exists,
                                            onClick = { openChapter(chapter) }
                                        ) { Text("穿梭") }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { chapterOpen = false }) { Text("关闭") }
            }
        )
    }

    selection?.let { selected ->
        AlertDialog(
            onDismissRequest = { selection = null },
            title = { Text("第 ${selected.index + 1} 段") },
            text = {
                Column {
                    Text(selected.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { selection = null; interruptAt = selected }) {
                        Text("在此处插话（开启新分支）")
                    }
                    TextButton(onClick = {
                        selection = null
                        cutAtRow(selected)
                    }) { Text("从此段接续（切掉后续原文，开启新分支）") }
                }
            },
            confirmButton = { TextButton(onClick = { selection = null }) { Text("关闭") } }
        )
    }

    interruptAt?.let { selected ->
        var action by remember(selected) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { interruptAt = null },
            title = { Text("在第 ${selected.index + 1} 段后插话") },
            text = {
                Column {
                    OutlinedTextField(value = action, onValueChange = { action = it },
                        label = { Text("你的台词或行动") }, modifier = Modifier.fillMaxWidth())
                    if (storyEndpoint == null) Text("请先在「我」中配置主线模型。")
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && storyEndpoint != null && action.isNotBlank(), onClick = {
                    interruptAt = null
                    cutAtRow(selected, action.trim())
                }) { Text("开启新分支") }
            },
            dismissButton = { TextButton(onClick = { interruptAt = null }) { Text("取消") } }
        )
    }

    profile?.let { character ->
        CharacterProfile(character, head?.turnId, currentSnapshot, store, config,
            onDismiss = { profile = null },
            onChat = { profile = null; onOpenFriendChat(it) })
    }

    // 编辑节点弹窗
    editTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("编辑并创建分支") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("原剧情分支会完整保留，修改后从上一节点重新生成。", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        label = { Text("玩家输入") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val newText = editText
                    editTarget = null
                    regenerate(target, newText)
                }) { Text("立即重生成") }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) { Text("取消") }
            }
        )
    }

    // 导演控制台弹窗
    if (directorOpen) {
        val currentTurnId = head?.turnId
        var playerJsonText by remember(currentTurnId) { mutableStateOf("{}") }
        var npcJsonText by remember(currentTurnId) { mutableStateOf("{}") }
        var worldJsonText by remember(currentTurnId) { mutableStateOf("{}") }
        var directorNote by remember { mutableStateOf("") }

        LaunchedEffect(directorOpen, currentTurnId) {
            if (directorOpen && currentTurnId != null) {
                store.snapshot(world.id, currentTurnId)?.let { snap ->
                    playerJsonText = snap.playerJson
                    npcJsonText = snap.npcJson
                    worldJsonText = snap.worldJson
                }
            }
        }

        AlertDialog(
            onDismissRequest = { directorOpen = false },
            title = { Text("导演控制台") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (currentTurnId == null) {
                        Text("当前尚未生成任何节点，先开始一轮剧情后再修改状态快照。")
                    } else {
                        Text("直接修改当前节点的状态快照（JSON），或快速将角色设为好友。", style = MaterialTheme.typography.bodySmall)
                        if (cast.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                cast.take(12).forEach { c ->
                                    OutlinedButton(onClick = {
                                        val obj = runCatching { JSONObject(npcJsonText) }.getOrDefault(JSONObject())
                                        val nodeObj = obj.optJSONObject(c.name) ?: JSONObject()
                                        val nextFriend = !nodeObj.optBoolean("friend", false)
                                        nodeObj.put("friend", nextFriend)
                                        obj.put(c.name, nodeObj)
                                        npcJsonText = obj.toString()
                                        directorNote = if (nextFriend) "已将「${c.name}」设为好友（点击保存生效）" else "已取消「${c.name}」好友"
                                    }) { Text(c.name) }
                                }
                            }
                        }
                        if (directorNote.isNotBlank()) {
                            Text(directorNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        OutlinedTextField(
                            value = playerJsonText,
                            onValueChange = { playerJsonText = it },
                            label = { Text("玩家状态 (playerJson)") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = npcJsonText,
                            onValueChange = { npcJsonText = it },
                            label = { Text("NPC 状态 (npcJson)") },
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = worldJsonText,
                            onValueChange = { worldJsonText = it },
                            label = { Text("世界状态 (worldJson)") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        TextButton(onClick = {
                            scope.launch {
                                val res = maybeTriggerProactiveMessage(
                                    world = world,
                                    nodeId = currentTurnId,
                                    lineage = path,
                                    cast = cast,
                                    npcJson = npcJsonText,
                                    allFriendMessages = allFriendMsgs,
                                    endpoint = friendEndpoint ?: storyEndpoint,
                                    config = config,
                                    store = store,
                                    force = true
                                )
                                if (res != null) {
                                    proactiveBanner = res
                                    directorOpen = false
                                } else {
                                    directorNote = "没有可用的好友或模型未配置"
                                }
                            }
                        }) { Text("测试触发一条好友主动消息") }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = currentTurnId != null, onClick = {
                    val tid = currentTurnId ?: return@TextButton
                    runCatching {
                        val p = JSONObject(playerJsonText).toString()
                        val n = JSONObject(npcJsonText).toString()
                        val wj = JSONObject(worldJsonText).toString()
                        scope.launch {
                            val oldSnap = store.snapshot(world.id, tid)
                            store.updateSnapshotInPlace(
                                world.id,
                                tid,
                                StateSnapshot(world.id, tid, p, n, wj, oldSnap?.sourceChapter)
                            )
                            directorOpen = false
                            status = "导演修改已保存"
                        }
                    }.onFailure {
                        directorNote = "JSON 格式有误：${it.message}"
                    }
                }) { Text("保存修改") }
            },
            dismissButton = {
                TextButton(onClick = { directorOpen = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun StoryParagraph(
    text: String, cast: List<Character>, worldId: String, config: AppConfig,
    reading: ReadingSettings, palette: WeaverPalette, marked: Boolean,
    onProfile: (Character) -> Unit, onSelect: () -> Unit
) {
    val speaker = remember(text, cast, worldId) { matchSpeaker(text, cast, worldId) }
    val shape = RoundedCornerShape(18.dp)
    val highlight = if (marked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    val bubble: @Composable (String, Modifier) -> Unit = { body, modifier ->
        Surface(shape = shape, color = palette.bubbleBg, shadowElevation = 0.6.dp,
            modifier = modifier.then(highlight).clickable(onClick = onSelect)) {
            Text(formatMixedDialogue(body, palette.dialogueColor,
                if (speaker == null) palette.narrationColor else palette.actionColor, reading.showInnerThought),
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
        }
    }
    if (speaker == null) {
        bubble(text, Modifier.fillMaxWidth())
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.clickable { onProfile(speaker) }) {
                CharacterAvatar(speaker, resolvedAvatar(config, speaker), size = 38.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(speaker.name, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { onProfile(speaker) }.padding(start = 4.dp, bottom = 3.dp))
                bubble(text.substring(text.indexOfAny(charArrayOf('：', ':')) + 1).trim(), Modifier)
            }
        }
    }
}
