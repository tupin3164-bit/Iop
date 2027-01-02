package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AiProvider(
    val displayName: String,
    val shortName: String,
    val requiresApiKey: Boolean,
    val defaultBaseUrl: String,
    val description: String
) {
    GEMINI(
        displayName = "Google Gemini",
        shortName = "Gemini",
        requiresApiKey = false,
        defaultBaseUrl = "firebase-ai-logic",
        description = "Built-in via Firebase AI Logic & App Check (no API key needed)"
    ),
    OPENAI(
        displayName = "OpenAI",
        shortName = "OpenAI",
        requiresApiKey = true,
        defaultBaseUrl = "https://api.openai.com/v1",
        description = "GPT-4o / GPT-4.1 family via your device-local API key"
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        shortName = "Claude",
        requiresApiKey = true,
        defaultBaseUrl = "https://api.anthropic.com/v1",
        description = "Claude 3.7 / 3.5 family via Anthropic Messages API"
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        shortName = "DeepSeek",
        requiresApiKey = true,
        defaultBaseUrl = "https://api.deepseek.com/v1",
        description = "DeepSeek Chat & Reasoner via OpenAI-compatible API"
    ),
    META_LLAMA(
        displayName = "Meta Llama",
        shortName = "Llama",
        requiresApiKey = true,
        defaultBaseUrl = "https://api.together.xyz/v1",
        description = "Llama 3.3 / 4 via OpenAI-compatible inference endpoint"
    ),
    CUSTOM(
        displayName = "Custom Endpoint",
        shortName = "Custom",
        requiresApiKey = true,
        defaultBaseUrl = "",
        description = "Any OpenAI-compatible /chat/completions HTTPS proxy or host"
    );

    companion object {
        fun fromRaw(raw: String?): AiProvider =
            entries.firstOrNull { it.name == raw } ?: GEMINI
    }
}

data class ModelOption(
    val provider: AiProvider,
    val modelId: String,
    val displayName: String,
    val badge: String,
    val supportsVision: Boolean = false
)

object ModelCatalog {
    val models: List<ModelOption> = listOf(
        ModelOption(AiProvider.GEMINI, "gemini-4-hydrogen", "Gemini 4 Hydrogen", "Default", supportsVision = true),
        ModelOption(AiProvider.GEMINI, "gemini-4-carbon", "Gemini 4 Carbon", "Reasoning", supportsVision = true),
        ModelOption(AiProvider.GEMINI, "gemini-4-neon", "Gemini 4 Neon", "Interactive", supportsVision = true),
        ModelOption(AiProvider.GEMINI, "gemini-4-helium", "Gemini 4 Helium", "General", supportsVision = true),
        ModelOption(AiProvider.GEMINI, "gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Fast", supportsVision = true),

        ModelOption(AiProvider.OPENAI, "gpt-4.1", "GPT-4.1", "Flagship", supportsVision = true),
        ModelOption(AiProvider.OPENAI, "gpt-4o-mini", "GPT-4o Mini", "Fast", supportsVision = true),
        ModelOption(AiProvider.OPENAI, "o3-mini", "o3-mini", "Reasoning", supportsVision = false),

        ModelOption(AiProvider.ANTHROPIC, "claude-3-7-sonnet-latest", "Claude 3.7 Sonnet", "Balanced", supportsVision = true),
        ModelOption(AiProvider.ANTHROPIC, "claude-3-5-haiku-latest", "Claude 3.5 Haiku", "Fast", supportsVision = false),

        ModelOption(AiProvider.DEEPSEEK, "deepseek-chat", "DeepSeek V3", "General"),
        ModelOption(AiProvider.DEEPSEEK, "deepseek-reasoner", "DeepSeek R1", "Reasoning"),

        ModelOption(AiProvider.META_LLAMA, "meta-llama/Llama-3.3-70B-Instruct-Turbo", "Llama 3.3 70B", "Open"),
        ModelOption(AiProvider.META_LLAMA, "meta-llama/Meta-Llama-3.1-8B-Instruct-Turbo", "Llama 3.1 8B", "Fast"),

        ModelOption(AiProvider.CUSTOM, "custom-model", "Custom Model ID", "Proxy")
    )

    fun modelsFor(provider: AiProvider): List<ModelOption> =
        models.filter { it.provider == provider }

    fun defaultModelFor(provider: AiProvider): ModelOption =
        modelsFor(provider).first()

    fun find(provider: AiProvider, modelId: String): ModelOption =
        models.firstOrNull { it.provider == provider && it.modelId == modelId }
            ?: ModelOption(provider, modelId.ifBlank { defaultModelFor(provider).modelId }, modelId.ifBlank { "Custom" }, "Custom")
}

enum class AppLanguage(
    val code: String,
    val nativeLabel: String,
    val englishName: String,
    val isRtl: Boolean
) {
    ENGLISH("en", "English", "English", false),
    URDU("ur", "اردو", "Urdu", true),
    ARABIC("ar", "العربية", "Arabic", true),
    HINDI("hi", "हिन्दी", "Hindi", false);

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class AccentTheme(val label: String) {
    AURORA("Aurora"),
    CYBER_CYAN("Cyber Cyan"),
    NEBULA_VIOLET("Nebula Violet"),
    OBSIDIAN_EMERALD("Emerald");

    companion object {
        fun fromRaw(raw: String?): AccentTheme =
            entries.firstOrNull { it.name == raw } ?: AURORA
    }
}

enum class MessageRole {
    USER, MODEL, SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: MODEL
    }
}

enum class AgentTaskStatus {
    PLANNED, AWAITING_CONFIRMATION, RUNNING, COMPLETED, CANCELLED, FAILED;

    companion object {
        fun fromRaw(raw: String?): AgentTaskStatus =
            entries.firstOrNull { it.name == raw } ?: PLANNED
    }
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "New Chat",
    val provider: String = AiProvider.GEMINI.name,
    val modelId: String = "gemini-4-hydrogen",
    val systemPrompt: String = DEFAULT_SYSTEM_PERSONA,
    val messageCount: Long = 0L,
    val lastMessagePreview: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val modelUsed: String = "",
    val providerUsed: String = AiProvider.GEMINI.name,
    val hasAttachment: Boolean = false,
    val attachmentLabel: String = "",
    val edited: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AgentStep(
    val stepId: String = "",
    val title: String = "",
    val detail: String = "",
    val actionType: String = "ANALYZE",
    val consequential: Boolean = false,
    val status: String = "PENDING",
    val result: String = ""
) {
    fun toMap(): Map<String, Any> = mapOf(
        "stepId" to stepId,
        "title" to title.take(160),
        "detail" to detail.take(800),
        "actionType" to actionType.take(40),
        "consequential" to consequential,
        "status" to status.take(30),
        "result" to result.take(1000)
    )
}

@Keep
@IgnoreExtraProperties
data class AgentTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val goal: String = "",
    val summary: String = "",
    val status: String = AgentTaskStatus.PLANNED.name,
    val steps: List<AgentStep> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val confirmed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    val userId: String = "",
    val selectedProvider: String = AiProvider.GEMINI.name,
    val selectedModelId: String = "gemini-4-hydrogen",
    val languageCode: String = AppLanguage.ENGLISH.code,
    val accentTheme: String = AccentTheme.AURORA.name,
    val ttsEnabled: Boolean = true,
    val autoSpeakLive: Boolean = true,
    val systemPersona: String = DEFAULT_SYSTEM_PERSONA,
    val historySyncEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class PendingAttachment(
    val uriString: String,
    val label: String,
    val mimeType: String,
    val isImage: Boolean,
    val extractedText: String? = null
)

const val DEFAULT_SYSTEM_PERSONA =
    "You are NUMAN ai, a concise, accurate, multilingual assistant fluent in English, Urdu, Arabic, and Hindi. Format code cleanly using fenced Markdown blocks. Be transparent about device limits and never claim to control Android system settings without explicit native permissions."
