package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.AgentStep
import com.example.data.ChatMessage
import com.example.data.MessageRole
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.max

private const val TAG = "GeminiAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class PlannedAgentResult(
    val summary: String,
    val steps: List<AgentStep>,
    val requiresConfirmation: Boolean
)

/**
 * Gemini inference repository backed exclusively by Firebase AI Logic (`Firebase.ai`) and App Check.
 * Uses explicit ThinkingLevel configuration and split-timeout failover to gemini-3.5-flash-lite
 * strictly for transient availability/timeout errors.
 */
class GeminiAiRepository {

    private val plannerSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(description = "Brief overview of the execution plan"),
                "requiresConfirmation" to Schema.boolean(
                    description = "True if any step is consequential, sensitive, or modifies external data"
                ),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "stepId" to Schema.string(description = "Short ID like s1, s2"),
                            "title" to Schema.string(description = "Concise step headline"),
                            "detail" to Schema.string(description = "Exact action or analysis to perform"),
                            "actionType" to Schema.enumeration(
                                values = listOf("ANALYZE", "DRAFT", "RESEARCH", "REVIEW", "CONFIRM", "SHARE"),
                                description = "Safe action category"
                            ),
                            "consequential" to Schema.boolean(
                                description = "True if the user must explicitly approve before running"
                            )
                        )
                    ),
                    description = "Ordered list of 2 to 6 actionable steps"
                )
            )
        )
    }

    private fun buildModel(
        modelId: String,
        systemInstructionText: String? = null,
        jsonSchema: Schema? = null,
        maxTokens: Int? = null
    ): GenerativeModel {
        val level = when (modelId) {
            "gemini-3.5-flash-lite" -> ThinkingLevel.MINIMAL
            "gemini-4-carbon" -> ThinkingLevel.MEDIUM
            else -> ThinkingLevel.LOW
        }
        val config = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
            if (jsonSchema != null) {
                responseMimeType = "application/json"
                responseSchema = jsonSchema
                maxOutputTokens = maxTokens ?: 4096
            } else if (maxTokens != null) {
                maxOutputTokens = maxTokens
            }
        }
        val instruction = systemInstructionText
            ?.takeIf { it.isNotBlank() }
            ?.let { text -> content { text(text) } }

        return Firebase.ai.generativeModel(
            modelName = modelId,
            generationConfig = config,
            systemInstruction = instruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        useFallback: Boolean,
        block: suspend (GenerativeModel, Boolean) -> T
    ): T {
        if (!useFallback) {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(primary, false) }
        }
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, false) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, true) }
    }

    suspend fun streamChatTurn(
        requestedModelId: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userPrompt: String,
        attachedBitmap: Bitmap? = null,
        onChunk: (accumulated: String, modelActuallyUsed: String) -> Unit
    ): Pair<String, String> {
        val safeModelId = requestedModelId.ifBlank { "gemini-4-hydrogen" }
        val primary = buildModel(safeModelId, systemInstruction)
        val fallback = buildModel(FALLBACK_MODEL, systemInstruction)

        val sdkHistory: List<Content> = history.takeLast(18).map { msg ->
            val role = if (MessageRole.fromRaw(msg.role) == MessageRole.USER) "user" else "model"
            content(role) { text(msg.content) }
        }

        val outgoingContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(userPrompt)
        }

        return runWithFallback(
            primary = primary,
            fallback = fallback,
            useFallback = safeModelId != FALLBACK_MODEL
        ) { model, isFallback ->
            val usedModel = if (isFallback) FALLBACK_MODEL else safeModelId
            val chat = model.startChat(history = sdkHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onChunk(buffer.toString(), usedModel)
                }
            }
            val finalText = buffer.toString()
            if (finalText.isBlank()) {
                throw IllegalStateException("Model returned an empty response.")
            }
            finalText to usedModel
        }
    }

    suspend fun planAgentTask(
        goal: String,
        languageInstruction: String
    ): PlannedAgentResult {
        val systemText = buildString {
            append("You are an AI task planning engine inside an Android assistant app. ")
            append("Break the user's goal into 2 to 6 clear, honest, safe steps. ")
            append("IMPORTANT: Never claim to have unrestricted background Android OS control, SMS access, contact reading, or silent app launching. ")
            append("Mark any step involving external sharing, financial/account impact, sending messages, or modifying user records as consequential=true. ")
            if (languageInstruction.isNotBlank()) {
                append(languageInstruction)
            }
        }
        val primary = buildModel(
            modelId = "gemini-4-hydrogen",
            systemInstructionText = systemText,
            jsonSchema = plannerSchema,
            maxTokens = 4096
        )
        val fallback = buildModel(
            modelId = FALLBACK_MODEL,
            systemInstructionText = systemText,
            jsonSchema = plannerSchema,
            maxTokens = 4096
        )

        val jsonText = runWithFallback(primary, fallback, useFallback = true) { model, _ ->
            val buffer = StringBuilder()
            model.generateContentStream("Plan this task:\n$goal").collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("Planner returned empty JSON.")
        }

        val obj = JSONObject(jsonText)
        val summary = obj.optString("summary", "Execution plan ready.")
        val rawSteps = obj.optJSONArray("steps")
        val steps = mutableListOf<AgentStep>()
        var anyConsequential = obj.optBoolean("requiresConfirmation", false)
        if (rawSteps != null) {
            for (i in 0 until rawSteps.length()) {
                val s = rawSteps.optJSONObject(i) ?: continue
                val consequential = s.optBoolean("consequential", false)
                if (consequential) anyConsequential = true
                steps.add(
                    AgentStep(
                        stepId = s.optString("stepId", "s${i + 1}"),
                        title = s.optString("title", "Step ${i + 1}"),
                        detail = s.optString("detail", ""),
                        actionType = s.optString("actionType", "ANALYZE"),
                        consequential = consequential,
                        status = "PENDING",
                        result = ""
                    )
                )
            }
        }
        return PlannedAgentResult(
            summary = summary,
            steps = steps.take(6),
            requiresConfirmation = anyConsequential
        )
    }

    suspend fun executeAgentStep(
        goal: String,
        step: AgentStep,
        priorResults: String,
        languageInstruction: String
    ): String {
        val systemText = buildString {
            append("You are executing a single safe analysis/drafting step for an Android AI Agent task. ")
            append("Provide a concise, immediately useful output (3-5 crisp lines max). ")
            append("Do not claim to have silently performed real-world OS or external API side effects; instead provide the drafted content or verified checklist ready for user action. ")
            append(languageInstruction)
        }
        val primary = buildModel("gemini-4-hydrogen", systemText, maxTokens = 1024)
        val fallback = buildModel(FALLBACK_MODEL, systemText, maxTokens = 1024)
        val prompt = """
            Overall goal: $goal
            Current step: ${step.title} (${step.actionType})
            Step detail: ${step.detail}
            Prior completed context: ${priorResults.ifBlank { "None yet" }}
        """.trimIndent()

        return runWithFallback(primary, fallback, useFallback = true) { model, _ ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString().ifBlank { "Completed analysis for ${step.title}." }
        }
    }

    suspend fun checkHealth(): ProviderTestResult {
        val start = System.currentTimeMillis()
        return try {
            val model = buildModel(FALLBACK_MODEL, "Reply with OK.", maxTokens = 16)
            val response = withTimeout(15_000L) {
                model.generateContent("Ping")
            }
            val elapsed = System.currentTimeMillis() - start
            val text = response.text.orEmpty()
            if (text.isNotBlank()) {
                ProviderTestResult(
                    ok = true,
                    message = "Firebase AI Logic connected (${FALLBACK_MODEL}) in ${elapsed}ms.",
                    latencyMs = elapsed
                )
            } else {
                ProviderTestResult(ok = false, message = "Connected but received empty output.", latencyMs = elapsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini health check failed", e)
            ProviderTestResult(
                ok = false,
                message = e.localizedMessage ?: "Firebase AI Logic check failed."
            )
        }
    }

    suspend fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val longest = max(bounds.outWidth, bounds.outHeight)
                if (longest <= 0) return@withContext null
                var sampleSize = 1
                while (longest / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode attached bitmap", e)
                null
            }
        }
}
