package com.storyweaver.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class TaskType(val key: String, val label: String, val description: String) {
    DEFAULT("default", "全局默认", "未单独指定任务时的兜底模型"),
    STORY("story", "主线剧情", "剧情推演、多人互动与世界模拟"),
    FRIEND("friend", "好友私聊", "独立私聊及 NPC 主动消息"),
    SUMMARY("summary", "记忆摘要", "长期记忆压缩与历史整理"),
    STATE("state", "状态分析", "人物关系、物品、实力与世界状态提取")
}

data class ModelProvider(
    val id: String,
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val models: List<String> = emptyList(),
    val enabled: Boolean = true,
    val availableModels: List<String> = models
) {
    fun withDiscoveredModels(discovered: List<String>): ModelProvider =
        copy(availableModels = (models + discovered).distinct())
}

data class WorldPlayer(val nickname: String = "玩家", val avatarPath: String = "") {
    fun addressInstruction(): String =
        "当前世界的玩家昵称为${JSONObject.quote(nickname)}。角色直接称呼玩家时请使用这个昵称。"
}

data class TaskRoute(
    val providerId: String = "",
    val model: String = ""
)

data class ResolvedEndpoint(
    val provider: ModelProvider,
    val model: String
)

data class ReadingSettings(
    val fontSize: Int = 17,
    val lineHeight: Int = 28,
    val letterSpacing: Float = 0.5f,
    val showInnerThought: Boolean = true,
    val narrativeStyle: String = "auto", // auto | light | formal
    val responseLength: String = "medium", // short | medium | long
    val livingWorldProtocol: Boolean = true
)

data class AppearanceSettings(
    val themeId: Int = 0, // 0 苹果极简 | 1 日系轻小说 | 2 沉浸电影
    val globalBgPath: String = "",
    val bgAlpha: Float = 0.68f,
    val bgBlur: Float = 0f,
    val autoStoryBackground: Boolean = true,
    val bubbleAlpha: Float = 0.78f
)

data class ProactiveSettings(
    val enabled: Boolean = true,
    val minTurnsCooldown: Int = 2,
    val triggerChancePercent: Int = 35
)

class AppConfig(context: Context) {
    private val prefs = context.getSharedPreferences("model_config", Context.MODE_PRIVATE)
    private val keyAlias = "weaver_api_v1"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(keyAlias, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(
                        keyAlias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }.generateKey()
    }

    private fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv:$body"
    }

    private fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        val parts = encoded.split(":")
        if (parts.size != 2) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP))
        )
        return String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }

    /**
     * Loads all saved providers. If migrating from the legacy single-provider config,
     * transparently converts it into the first provider entry without losing the Key.
     */
    fun loadProviders(): List<ModelProvider> {
        val raw = prefs.getString("providers_v2", null)
        if (!raw.isNullOrBlank()) {
            return runCatching {
                val arr = JSONArray(raw)
                val routes = loadTaskRoutes().values
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val id = o.getString("id")
                    val apiKey = runCatching {
                        decrypt(prefs.getString("provider_key_$id", "").orEmpty())
                    }.getOrDefault("")
                    val modelsArr = o.optJSONArray("models") ?: JSONArray()
                    val models = (0 until modelsArr.length()).mapNotNull { idx ->
                        modelsArr.optString(idx).takeIf { it.isNotBlank() }
                    }
                    val catalog = o.optJSONArray("availableModels")
                    // Older versions also allowed routes to reference a manually configured ID.
                    val selected = if (catalog == null) (models + routes.filter { it.providerId == id }
                        .map { it.model }.filter { it.isNotBlank() }).distinct() else models.distinct()
                    val available = if (catalog == null) selected else
                        (selected + (0 until catalog.length()).map { catalog.optString(it) }.filter { it.isNotBlank() }).distinct()
                    ModelProvider(
                        id = id,
                        name = o.optString("name", "未命名服务商"),
                        baseUrl = o.optString("baseUrl", "https://api.openai.com/v1"),
                        apiKey = apiKey,
                        models = selected,
                        availableModels = available,
                        enabled = o.optBoolean("enabled", true)
                    )
                }
            }.getOrDefault(emptyList())
        }

        // Legacy migration from 19fa603
        val legacyBase = prefs.getString("base", null)
        val legacyModel = prefs.getString("model", "").orEmpty()
        val legacySecret = prefs.getString("secret", "").orEmpty()
        val legacyKey = runCatching { decrypt(legacySecret) }.getOrDefault("")
        if (!legacyBase.isNullOrBlank() || legacyKey.isNotBlank() || legacyModel.isNotBlank()) {
            val id = "legacy-default"
            val migrated = listOf(
                ModelProvider(
                    id = id,
                    name = "默认服务商",
                    baseUrl = legacyBase ?: "https://api.openai.com/v1",
                    apiKey = legacyKey,
                    models = listOf(legacyModel, prefs.getString("friend_model", "").orEmpty(),
                        prefs.getString("state_model", "").orEmpty()).filter { it.isNotBlank() }.distinct(),
                    enabled = true
                )
            )
            saveProviders(migrated)
            if (legacyModel.isNotBlank()) {
                saveTaskRoute(TaskType.DEFAULT, TaskRoute(id, legacyModel))
            }
            val legacyFriend = prefs.getString("friend_model", "").orEmpty()
            if (legacyFriend.isNotBlank()) {
                saveTaskRoute(TaskType.FRIEND, TaskRoute(id, legacyFriend))
            }
            val legacyState = prefs.getString("state_model", "").orEmpty()
            if (legacyState.isNotBlank()) {
                saveTaskRoute(TaskType.STATE, TaskRoute(id, legacyState))
            }
            return migrated
        }

        // Sensible starter template (disabled until key is filled)
        return emptyList()
    }

    fun saveProviders(providers: List<ModelProvider>) {
        val arr = JSONArray()
        val editor = prefs.edit()
        val validIds = providers.map { it.id }.toSet()

        // Clean up keys for deleted providers
        prefs.all.keys
            .filter { it.startsWith("provider_key_") && it.removePrefix("provider_key_") !in validIds }
            .forEach { editor.remove(it) }

        providers.forEach { p ->
            val modelsArr = JSONArray()
            p.models.forEach { modelsArr.put(it) }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name.trim().ifBlank { "未命名服务商" })
                    .put("baseUrl", p.baseUrl.trim())
                    .put("models", modelsArr)
                    .put("availableModels", JSONArray(p.availableModels))
                    .put("enabled", p.enabled)
            )
            val encrypted = encrypt(p.apiKey)
            editor.putString("provider_key_${p.id}", encrypted)
        }
        editor.putString("providers_v2", arr.toString())
        check(editor.commit()) { "服务商配置保存失败" }
    }

    fun newProviderId(): String = "prov_" + UUID.randomUUID().toString().take(8)

    fun loadTaskRoutes(): Map<TaskType, TaskRoute> {
        val raw = prefs.getString("task_routes_v2", null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            TaskType.entries.associateWith { type ->
                val r = obj.optJSONObject(type.key)
                if (r == null) TaskRoute()
                else TaskRoute(
                    providerId = r.optString("providerId", ""),
                    model = r.optString("model", "")
                )
            }
        }.getOrDefault(emptyMap())
    }

    fun saveTaskRoute(type: TaskType, route: TaskRoute) {
        val current = loadTaskRoutes().toMutableMap()
        current[type] = route
        saveTaskRoutes(current)
    }

    fun saveTaskRoutes(routes: Map<TaskType, TaskRoute>) {
        val obj = JSONObject()
        routes.forEach { (type, route) ->
            obj.put(
                type.key,
                JSONObject()
                    .put("providerId", route.providerId)
                    .put("model", route.model.trim())
            )
        }
        check(prefs.edit().putString("task_routes_v2", obj.toString()).commit()) { "任务模型路由保存失败" }
    }

    fun resolveEndpoint(
        task: TaskType,
        providers: List<ModelProvider> = loadProviders(),
        routes: Map<TaskType, TaskRoute> = loadTaskRoutes()
    ): ResolvedEndpoint? {
        return selectEndpoint(task, providers, routes)
    }

    fun player(worldId: String) = WorldPlayer(
        prefs.getString("player_name_$worldId", null) ?: "玩家",
        prefs.getString("player_avatar_$worldId", "").orEmpty()
    )

    fun savePlayer(worldId: String, player: WorldPlayer) {
        require(worldId.isNotBlank() && player.nickname.isNotBlank())
        check(prefs.edit().putString("player_name_$worldId", player.nickname)
            .putString("player_avatar_$worldId", player.avatarPath).commit()) { "玩家资料保存失败" }
    }

    // Selected world
    fun selectedWorldId(): String = prefs.getString("world", "").orEmpty()
    fun saveSelectedWorldId(id: String) {
        prefs.edit().putString("world", id).apply()
    }

    // Bookmarks
    fun bookmarks(worldId: String): Set<String> =
        prefs.getStringSet("bookmarks_$worldId", emptySet())?.toSet() ?: emptySet()

    fun saveBookmarks(worldId: String, ids: Set<String>) {
        check(prefs.edit().putStringSet("bookmarks_$worldId", ids).commit()) { "书签保存失败" }
    }

    // Reading Settings
    fun loadReading(): ReadingSettings = ReadingSettings(
        fontSize = prefs.getString("font_size", "17")?.toIntOrNull()?.coerceIn(14, 24) ?: 17,
        lineHeight = prefs.getString("line_height", "28")?.toIntOrNull()?.coerceIn(24, 42) ?: 28,
        letterSpacing = prefs.getString("letter_spacing", "0.5")?.toFloatOrNull()?.coerceIn(0f, 2f) ?: 0.5f,
        showInnerThought = prefs.getBoolean("show_inner_thought", true),
        narrativeStyle = prefs.getString("narrative_style", "auto") ?: "auto",
        responseLength = prefs.getString("response_length", "medium") ?: "medium",
        livingWorldProtocol = prefs.getBoolean("living_world_protocol", true)
    )

    fun saveReading(s: ReadingSettings) {
        prefs.edit()
            .putString("font_size", s.fontSize.toString())
            .putString("line_height", s.lineHeight.toString())
            .putString("letter_spacing", s.letterSpacing.toString())
            .putBoolean("show_inner_thought", s.showInnerThought)
            .putString("narrative_style", s.narrativeStyle)
            .putString("response_length", s.responseLength)
            .putBoolean("living_world_protocol", s.livingWorldProtocol)
            .apply()
    }

    // Appearance Settings
    fun loadAppearance(): AppearanceSettings = AppearanceSettings(
        themeId = prefs.getInt("theme_id", 0).coerceIn(0, 2),
        globalBgPath = prefs.getString("global_bg_path", "").orEmpty(),
        bgAlpha = prefs.getFloat("bg_alpha", 0.68f).coerceIn(0f, 1f),
        bgBlur = prefs.getFloat("bg_blur", 0f).coerceIn(0f, 24f),
        autoStoryBackground = prefs.getBoolean("auto_story_background", true),
        bubbleAlpha = prefs.getFloat("bubble_alpha", 0.78f).coerceIn(0.35f, 1f)
    )

    fun saveAppearance(s: AppearanceSettings) {
        prefs.edit()
            .putInt("theme_id", s.themeId)
            .putString("global_bg_path", s.globalBgPath)
            .putFloat("bg_alpha", s.bgAlpha)
            .putFloat("bg_blur", s.bgBlur)
            .putBoolean("auto_story_background", s.autoStoryBackground)
            .putFloat("bubble_alpha", s.bubbleAlpha)
            .apply()
    }

    fun worldBgPath(worldId: String): String =
        prefs.getString("world_bg_$worldId", "").orEmpty()

    fun saveWorldBgPath(worldId: String, path: String) {
        prefs.edit().putString("world_bg_$worldId", path).apply()
    }

    fun customAvatarPath(worldId: String, characterId: String): String =
        prefs.getString("avatar_${worldId}_$characterId", "").orEmpty()

    fun saveCustomAvatarPath(worldId: String, characterId: String, path: String) {
        prefs.edit().putString("avatar_${worldId}_$characterId", path).apply()
    }

    private val avatarChanges = MutableStateFlow(0L)
    val avatarRevision = avatarChanges.asStateFlow()

    fun globalAvatarPath(key: String): String =
        prefs.getString("global_avatar_$key", "").orEmpty()

    fun saveGlobalAvatarPath(key: String, path: String) {
        prefs.edit().putString("global_avatar_$key", path).apply()
        avatarChanges.value++
    }

    fun saveGlobalAvatarPath(character: Character, path: String) {
        // One preference edit also replaces the legacy override in the world being edited.
        prefs.edit()
            .remove("avatar_${character.worldId}_${character.id}")
            .putString("global_avatar_${character.id}", path)
            .putString("global_avatar_${character.name}", path)
            .apply()
        avatarChanges.value++
    }

    fun resolveAvatarPath(worldId: String, characterId: String, characterName: String): String =
        customAvatarPath(worldId, characterId).ifBlank {
            globalAvatarPath(characterId).ifBlank { globalAvatarPath(characterName) }
        }

    fun readingPosition(worldId: String): Pair<String, Int>? {
        val value = prefs.getString("paragraph_$worldId", null) ?: return null
        val index = value.substringAfterLast('/').toIntOrNull() ?: return null
        return value.substringBeforeLast('/') to index
    }

    fun saveReadingPosition(worldId: String, turnId: String, index: Int) {
        prefs.edit().putString("paragraph_$worldId", "$turnId/$index").apply()
    }

    // Proactive NPC Messaging
    fun loadProactive(): ProactiveSettings = ProactiveSettings(
        enabled = prefs.getBoolean("proactive_enabled", true),
        minTurnsCooldown = prefs.getInt("proactive_cooldown", 2).coerceIn(1, 10),
        triggerChancePercent = prefs.getInt("proactive_chance", 35).coerceIn(5, 100)
    )

    fun saveProactive(s: ProactiveSettings) {
        prefs.edit()
            .putBoolean("proactive_enabled", s.enabled)
            .putInt("proactive_cooldown", s.minTurnsCooldown)
            .putInt("proactive_chance", s.triggerChancePercent)
            .apply()
    }

    fun isCharacterMuted(worldId: String, characterId: String): Boolean =
        prefs.getBoolean("mute_${worldId}_$characterId", false)

    fun setCharacterMuted(worldId: String, characterId: String, muted: Boolean) {
        prefs.edit().putBoolean("mute_${worldId}_$characterId", muted).apply()
    }
}

internal fun selectEndpoint(
    task: TaskType, providers: List<ModelProvider>, routes: Map<TaskType, TaskRoute>
): ResolvedEndpoint? {
    val enabled = providers.filter { it.enabled && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank() }
    if (enabled.isEmpty()) return null

    val direct = routes[task]
    val defaultRoute = routes[TaskType.DEFAULT]

    fun match(route: TaskRoute?): ResolvedEndpoint? {
        if (route == null || route.model.isBlank()) return null
        val prov = enabled.firstOrNull { it.id == route.providerId && route.model in it.models } ?: return null
        return ResolvedEndpoint(prov, route.model)
    }

    return match(direct)
        ?: match(defaultRoute)
        ?: enabled.firstOrNull { it.models.isNotEmpty() }?.let { ResolvedEndpoint(it, it.models.first()) }
}
