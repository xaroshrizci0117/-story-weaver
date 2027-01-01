package com.storyweaver.app.network

import com.storyweaver.app.data.ModelProvider
import com.storyweaver.app.data.ResolvedEndpoint
import com.storyweaver.app.data.Store
import com.storyweaver.app.data.TaskType
import com.storyweaver.app.data.UsageRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

data class UsageMetrics(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val durationMs: Long = 0L
)

data class ChatResult(
    val content: String,
    val usage: UsageMetrics
)

class WeaverApi(
    private val baseUrl: String,
    private val apiKey: String
) {
    constructor(provider: ModelProvider) : this(provider.baseUrl, provider.apiKey)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private fun buildRequest(path: String): Request.Builder {
        val normalized = baseUrl.trim().trimEnd('/')
        require(normalized.startsWith("https://")) { "API 地址必须以 https:// 开头" }
        require(apiKey.isNotBlank()) { "请先填写 API Key" }
        return Request.Builder()
            .url("$normalized$path")
            .header("Authorization", "Bearer ${apiKey.trim()}")
    }

    private fun friendlyHttpError(code: Int, body: String): String {
        val serverMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        val detail = if (serverMsg.isNotBlank()) "（$serverMsg）" else ""
        return when (code) {
            401 -> "API 密钥无效或已过期 (401)$detail"
            402 -> "账户余额不足 (402)$detail"
            403 -> "无权限访问该模型或接口 (403)$detail"
            404 -> "模型或接口地址不存在 (404)$detail"
            429 -> "请求过于频繁或触发限流 (429)$detail"
            in 500..599 -> "服务商服务器异常 ($code)$detail"
            else -> "请求失败 (HTTP $code)$detail"
        }
    }

    private fun executeJson(req: Request): JSONObject {
        client.newCall(req).execute().use { r ->
            val raw = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                error(friendlyHttpError(r.code, raw))
            }
            if (raw.isBlank()) error("接口返回空响应")
            return JSONObject(raw)
        }
    }

    suspend fun fetchModels(): List<String> = withContext(Dispatchers.IO) {
        val json = executeJson(buildRequest("/models").get().build())
        val data = json.optJSONArray("data") ?: error("响应缺少 data 字段")
        List(data.length()) { data.getJSONObject(it).getString("id") }.distinct().sorted()
    }

    suspend fun chat(
        model: String,
        messages: JSONArray,
        temperature: Double = 0.85
    ): ChatResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", false)
            .put("temperature", temperature)
        val json = executeJson(
            buildRequest("/chat/completions")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
        )
        val msgObj = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
        val content = (if (msgObj == null || msgObj.isNull("content")) null else msgObj.optString("content"))
            ?.takeIf { it.isNotBlank() }
            ?: error("模型未返回正文内容")
        val usageObj = json.optJSONObject("usage")
        val duration = System.currentTimeMillis() - started
        ChatResult(
            content = content,
            usage = UsageMetrics(
                promptTokens = usageObj?.optInt("prompt_tokens", 0) ?: 0,
                completionTokens = usageObj?.optInt("completion_tokens", 0) ?: 0,
                durationMs = duration
            )
        )
    }

    suspend fun stream(
        model: String,
        messages: JSONArray,
        temperature: Double = 0.85,
        onDelta: (String) -> Unit
    ): ChatResult {
        val started = System.currentTimeMillis()
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            .put("temperature", temperature)
            .put("stream_options", JSONObject().put("include_usage", true))

        val call = client.newCall(
            buildRequest("/chat/completions")
                .header("Accept", "text/event-stream")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
        )
        val events = Channel<String>(Channel.UNLIMITED)
        var promptTokens = 0
        var completionTokens = 0

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                events.close(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { r ->
                        if (!r.isSuccessful) {
                            val errBody = r.body?.string().orEmpty()
                            error(friendlyHttpError(r.code, errBody))
                        }
                        val source = r.body?.source() ?: error("空响应体")
                        var done = false
                        var receivedContent = false
                        while (!source.exhausted()) {
                            val line = source.readUtf8Line() ?: break
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") {
                                done = true
                                break
                            }
                            if (data.isEmpty()) continue
                            val obj = JSONObject(data)
                            if (obj.has("error")) {
                                val msg = obj.optJSONObject("error")?.optString("message").orEmpty()
                                error(if (msg.isNotBlank()) "模型返回错误：$msg" else "模型返回错误")
                            }
                            obj.optJSONObject("usage")?.let { u ->
                                promptTokens = u.optInt("prompt_tokens", promptTokens)
                                completionTokens = u.optInt("completion_tokens", completionTokens)
                            }
                            val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: continue
                            val deltaObj = choice.optJSONObject("delta")
                            val delta = if (deltaObj == null || deltaObj.isNull("content")) "" else deltaObj.optString("content", "")
                            if (delta.isNotEmpty()) {
                                receivedContent = true
                                events.trySend(delta)
                            }
                            val finish = if (choice.isNull("finish_reason")) "" else choice.optString("finish_reason", "")
                            if (finish.equals("stop", ignoreCase = true) ||
                                finish.equals("length", ignoreCase = true) ||
                                finish.equals("max_tokens", ignoreCase = true) ||
                                finish.equals("content_filter", ignoreCase = true) ||
                                finish.equals("end_turn", ignoreCase = true)
                            ) {
                                done = true
                            }
                        }
                        check(done || receivedContent) { "流式响应意外中断" }
                    }
                    events.close()
                } catch (e: Exception) {
                    events.close(e)
                }
            }
        })

        val result = StringBuilder()
        try {
            for (delta in events) {
                result.append(delta)
                onDelta(delta)
            }
            check(result.isNotBlank()) { "模型未返回正文" }
            val duration = System.currentTimeMillis() - started
            val estCompletion = if (completionTokens > 0) completionTokens else (result.length / 2).coerceAtLeast(1)
            return ChatResult(
                content = result.toString(),
                usage = UsageMetrics(
                    promptTokens = promptTokens,
                    completionTokens = estCompletion,
                    durationMs = duration
                )
            )
        } finally {
            call.cancel()
            events.cancel()
        }
    }
}

suspend fun recordUsage(
    store: Store,
    endpoint: ResolvedEndpoint,
    task: TaskType,
    metrics: UsageMetrics,
    success: Boolean,
    error: String = ""
) {
    runCatching {
        store.addUsageRecord(
            UsageRecord(
                id = UUID.randomUUID().toString(),
                providerId = endpoint.provider.id,
                providerName = endpoint.provider.name,
                model = endpoint.model,
                task = task.label,
                promptTokens = metrics.promptTokens,
                completionTokens = metrics.completionTokens,
                durationMs = metrics.durationMs,
                success = success,
                error = error.take(200),
                created = System.currentTimeMillis()
            )
        )
    }
}

fun stripJsonFence(raw: String): String {
    var text = raw.trim()
    if (text.startsWith("```json", ignoreCase = true)) {
        text = text.removePrefix("```json").removePrefix("```JSON")
    } else if (text.startsWith("```")) {
        text = text.removePrefix("```")
    }
    if (text.endsWith("```")) {
        text = text.removeSuffix("```")
    }
    return text.trim()
}
