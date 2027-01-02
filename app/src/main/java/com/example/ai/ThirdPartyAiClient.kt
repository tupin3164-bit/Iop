package com.example.ai

import com.example.data.AiProvider
import com.example.data.ChatMessage
import com.example.data.LocalProviderSecrets
import com.example.data.MessageRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ProviderTestResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

/**
 * Direct HTTPS client for user-configured third-party AI providers.
 * Requires the user's own API key stored locally on device via DataStore.
 * Never fabricates responses or hides authentication/rate-limit errors.
 */
class ThirdPartyAiClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun resolveEndpoint(provider: AiProvider, secrets: LocalProviderSecrets): String {
        val base = when (provider) {
            AiProvider.CUSTOM -> secrets.customBaseUrl.trim().trimEnd('/')
            else -> provider.defaultBaseUrl.trimEnd('/')
        }
        if (base.isBlank()) {
            throw IllegalStateException("Please set an HTTPS endpoint URL in Settings for Custom provider.")
        }
        if (!base.startsWith("https://") && !base.startsWith("http://localhost") && !base.startsWith("http://10.0.2.2")) {
            throw IllegalStateException("For security, custom endpoints must use https:// (except localhost).")
        }
        return when (provider) {
            AiProvider.ANTHROPIC -> if (base.endsWith("/messages")) base else "$base/messages"
            else -> if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        }
    }

    fun streamChat(
        provider: AiProvider,
        modelId: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String,
        secrets: LocalProviderSecrets
    ): Flow<String> = flow {
        val apiKey = secrets.keyFor(provider).trim()
        if (apiKey.isBlank()) {
            throw IllegalStateException(
                "No API key configured for ${provider.displayName}. Open Settings to add your key or switch to built-in Gemini."
            )
        }
        val endpoint = resolveEndpoint(provider, secrets)
        val request = if (provider == AiProvider.ANTHROPIC) {
            buildAnthropicRequest(endpoint, apiKey, modelId, systemPrompt, history, userPrompt, stream = true)
        } else {
            buildOpenAiRequest(endpoint, apiKey, modelId, systemPrompt, history, userPrompt, stream = true)
        }

        val response = httpClient.newCall(request).execute()
        response.use { res ->
            if (!res.isSuccessful) {
                val errBody = res.body?.string().orEmpty().take(500)
                throw IOException(friendlyHttpError(provider, res.code, errBody))
            }
            val body = res.body ?: throw IOException("Empty response body from ${provider.displayName}.")
            val source = body.source()
            var emittedAny = false
            val rawBuffer = StringBuilder()

            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isBlank()) continue
                    val delta = if (provider == AiProvider.ANTHROPIC) {
                        parseAnthropicDelta(data)
                    } else {
                        parseOpenAiDelta(data)
                    }
                    if (!delta.isNullOrEmpty()) {
                        emittedAny = true
                        emit(delta)
                    }
                } else if (!emittedAny && line.isNotBlank()) {
                    rawBuffer.append(line)
                }
            }

            if (!emittedAny && rawBuffer.isNotBlank()) {
                val fallbackText = if (provider == AiProvider.ANTHROPIC) {
                    runCatching {
                        val content = JSONObject(rawBuffer.toString()).optJSONArray("content")
                        content?.optJSONObject(0)?.optString("text").orEmpty()
                    }.getOrDefault("")
                } else {
                    runCatching {
                        val choices = JSONObject(rawBuffer.toString()).optJSONArray("choices")
                        choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
                    }.getOrDefault("")
                }
                if (fallbackText.isNotEmpty()) {
                    emit(fallbackText)
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun testConnection(
        provider: AiProvider,
        modelId: String,
        secrets: LocalProviderSecrets
    ): ProviderTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val apiKey = secrets.keyFor(provider).trim()
            if (apiKey.isBlank()) {
                return@withContext ProviderTestResult(
                    ok = false,
                    message = "Missing API key for ${provider.displayName}. Enter your key first."
                )
            }
            val endpoint = resolveEndpoint(provider, secrets)
            val request = if (provider == AiProvider.ANTHROPIC) {
                buildAnthropicRequest(
                    endpoint = endpoint,
                    apiKey = apiKey,
                    modelId = modelId,
                    systemPrompt = "Reply with OK.",
                    history = emptyList(),
                    userPrompt = "Ping",
                    stream = false,
                    maxTokens = 8
                )
            } else {
                buildOpenAiRequest(
                    endpoint = endpoint,
                    apiKey = apiKey,
                    modelId = modelId,
                    systemPrompt = "Reply with OK.",
                    history = emptyList(),
                    userPrompt = "Ping",
                    stream = false,
                    maxTokens = 8
                )
            }
            httpClient.newCall(request).execute().use { res ->
                val elapsed = System.currentTimeMillis() - start
                if (res.isSuccessful) {
                    ProviderTestResult(
                        ok = true,
                        message = "Connected to ${provider.displayName} (${modelId}) in ${elapsed}ms.",
                        latencyMs = elapsed
                    )
                } else {
                    val body = res.body?.string().orEmpty().take(300)
                    ProviderTestResult(
                        ok = false,
                        message = friendlyHttpError(provider, res.code, body),
                        latencyMs = elapsed
                    )
                }
            }
        } catch (e: Exception) {
            ProviderTestResult(
                ok = false,
                message = e.localizedMessage ?: "Connection failed for ${provider.displayName}."
            )
        }
    }

    private fun buildOpenAiRequest(
        endpoint: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String,
        stream: Boolean,
        maxTokens: Int? = null
    ): Request {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        history.takeLast(16).forEach { msg ->
            val role = if (MessageRole.fromRaw(msg.role) == MessageRole.USER) "user" else "assistant"
            messages.put(JSONObject().put("role", role).put("content", msg.content))
        }
        messages.put(JSONObject().put("role", "user").put("content", userPrompt))

        val payload = JSONObject()
            .put("model", modelId)
            .put("messages", messages)
            .put("stream", stream)
        if (maxTokens != null) {
            payload.put("max_tokens", maxTokens)
        }

        return Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun buildAnthropicRequest(
        endpoint: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        userPrompt: String,
        stream: Boolean,
        maxTokens: Int = 2048
    ): Request {
        val messages = JSONArray()
        history.takeLast(16).forEach { msg ->
            val role = if (MessageRole.fromRaw(msg.role) == MessageRole.USER) "user" else "assistant"
            messages.put(JSONObject().put("role", role).put("content", msg.content))
        }
        messages.put(JSONObject().put("role", "user").put("content", userPrompt))

        val payload = JSONObject()
            .put("model", modelId)
            .put("max_tokens", maxTokens)
            .put("stream", stream)
            .put("messages", messages)
        if (systemPrompt.isNotBlank()) {
            payload.put("system", systemPrompt)
        }

        return Request.Builder()
            .url(endpoint)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun parseOpenAiDelta(data: String): String? = runCatching {
        val root = JSONObject(data)
        val choices = root.optJSONArray("choices") ?: return null
        val first = choices.optJSONObject(0) ?: return null
        val delta = first.optJSONObject("delta")
        delta?.optString("content")?.takeIf { it.isNotEmpty() }
            ?: first.optJSONObject("message")?.optString("content")?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun parseAnthropicDelta(data: String): String? = runCatching {
        val root = JSONObject(data)
        val type = root.optString("type")
        if (type == "content_block_delta") {
            root.optJSONObject("delta")?.optString("text")?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
    }.getOrNull()

    private fun friendlyHttpError(provider: AiProvider, code: Int, body: String): String {
        val extracted = runCatching {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message").orEmpty()
                .ifBlank { obj.optString("message") }
        }.getOrDefault("")
        val detail = extracted.ifBlank { body.take(160) }
        return when (code) {
            401, 403 -> "${provider.displayName} rejected the API key ($code). Check your key in Settings. $detail".trim()
            404 -> "${provider.displayName} endpoint or model not found ($code). Verify model ID & URL. $detail".trim()
            429 -> "${provider.displayName} rate limit or quota exceeded (429). Please retry later. $detail".trim()
            503, 504 -> "${provider.displayName} is temporarily unavailable ($code). Please try again."
            else -> "${provider.displayName} error ($code): $detail".trim()
        }
    }
}
