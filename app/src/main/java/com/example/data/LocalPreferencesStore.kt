package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.agentDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "universal_ai_local_settings"
)

/**
 * Strictly device-local DataStore for optional third-party provider API keys and custom endpoint URL.
 * API keys are NEVER written to Firestore or hardcoded in source code.
 */
data class LocalProviderSecrets(
    val openAiKey: String = "",
    val anthropicKey: String = "",
    val deepSeekKey: String = "",
    val llamaKey: String = "",
    val customKey: String = "",
    val customBaseUrl: String = "",
    val customModelId: String = "custom-model",
    val speechRatePreset: String = "NORMAL",
    val privacyNoticeDismissed: Boolean = false
) {
    fun keyFor(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> ""
        AiProvider.OPENAI -> openAiKey
        AiProvider.ANTHROPIC -> anthropicKey
        AiProvider.DEEPSEEK -> deepSeekKey
        AiProvider.META_LLAMA -> llamaKey
        AiProvider.CUSTOM -> customKey
    }
}

class LocalPreferencesStore(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val OPENAI_KEY = stringPreferencesKey("openai_api_key")
        val ANTHROPIC_KEY = stringPreferencesKey("anthropic_api_key")
        val DEEPSEEK_KEY = stringPreferencesKey("deepseek_api_key")
        val LLAMA_KEY = stringPreferencesKey("llama_api_key")
        val CUSTOM_KEY = stringPreferencesKey("custom_api_key")
        val CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        val CUSTOM_MODEL_ID = stringPreferencesKey("custom_model_id")
        val SPEECH_RATE = stringPreferencesKey("speech_rate_preset")
        val PRIVACY_DISMISSED = booleanPreferencesKey("privacy_notice_dismissed")
    }

    val secretsFlow: Flow<LocalProviderSecrets> = appContext.agentDataStore.data.map { prefs ->
        LocalProviderSecrets(
            openAiKey = prefs[Keys.OPENAI_KEY].orEmpty(),
            anthropicKey = prefs[Keys.ANTHROPIC_KEY].orEmpty(),
            deepSeekKey = prefs[Keys.DEEPSEEK_KEY].orEmpty(),
            llamaKey = prefs[Keys.LLAMA_KEY].orEmpty(),
            customKey = prefs[Keys.CUSTOM_KEY].orEmpty(),
            customBaseUrl = prefs[Keys.CUSTOM_BASE_URL].orEmpty(),
            customModelId = prefs[Keys.CUSTOM_MODEL_ID].orEmpty().ifBlank { "custom-model" },
            speechRatePreset = prefs[Keys.SPEECH_RATE].orEmpty().ifBlank { "NORMAL" },
            privacyNoticeDismissed = prefs[Keys.PRIVACY_DISMISSED] ?: false
        )
    }

    suspend fun getSecrets(): LocalProviderSecrets = secretsFlow.first()

    suspend fun saveProviderKey(provider: AiProvider, key: String) {
        appContext.agentDataStore.edit { prefs ->
            when (provider) {
                AiProvider.GEMINI -> Unit
                AiProvider.OPENAI -> prefs[Keys.OPENAI_KEY] = key.trim()
                AiProvider.ANTHROPIC -> prefs[Keys.ANTHROPIC_KEY] = key.trim()
                AiProvider.DEEPSEEK -> prefs[Keys.DEEPSEEK_KEY] = key.trim()
                AiProvider.META_LLAMA -> prefs[Keys.LLAMA_KEY] = key.trim()
                AiProvider.CUSTOM -> prefs[Keys.CUSTOM_KEY] = key.trim()
            }
        }
    }

    suspend fun saveCustomEndpoint(baseUrl: String, modelId: String) {
        appContext.agentDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_BASE_URL] = baseUrl.trim()
            prefs[Keys.CUSTOM_MODEL_ID] = modelId.trim().ifBlank { "custom-model" }
        }
    }

    suspend fun saveSpeechRate(preset: String) {
        appContext.agentDataStore.edit { prefs ->
            prefs[Keys.SPEECH_RATE] = preset
        }
    }

    suspend fun clearAllSecrets() {
        appContext.agentDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
