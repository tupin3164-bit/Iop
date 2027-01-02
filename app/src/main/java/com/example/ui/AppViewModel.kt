package com.example.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiAiRepository
import com.example.ai.GeminiLiveVoiceManager
import com.example.ai.ProviderTestResult
import com.example.ai.ThirdPartyAiClient
import com.example.data.AccentTheme
import com.example.data.AgentStep
import com.example.data.AgentTask
import com.example.data.AgentTaskStatus
import com.example.data.AiProvider
import com.example.data.AppLanguage
import com.example.data.ChatMessage
import com.example.data.Conversation
import com.example.data.DEFAULT_SYSTEM_PERSONA
import com.example.data.FirestoreRepository
import com.example.data.LocalPreferencesStore
import com.example.data.LocalProviderSecrets
import com.example.data.MessageRole
import com.example.data.ModelCatalog
import com.example.data.PendingAttachment
import com.example.data.UserPreferences
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "AppViewModel"

sealed interface DataUiState<out T> {
    data object Loading : DataUiState<Nothing>
    data class Success<T>(val data: T) : DataUiState<T>
    data class Error(val message: String) : DataUiState<Nothing>
}

data class StreamingMessageState(
    val conversationId: String,
    val content: String,
    val modelUsed: String,
    val providerUsed: AiProvider
)

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(
    val userId: String,
    private val firestoreRepository: FirestoreRepository,
    private val localStore: LocalPreferencesStore,
    private val geminiRepo: GeminiAiRepository,
    private val thirdPartyClient: ThirdPartyAiClient,
    val voiceManager: GeminiLiveVoiceManager
) : ViewModel() {

    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    val conversationsState: StateFlow<DataUiState<List<Conversation>>> =
        firestoreRepository.observeConversations()
            .map<List<Conversation>, DataUiState<List<Conversation>>> { list ->
                if (_selectedConversationId.value == null && list.isNotEmpty()) {
                    _selectedConversationId.value = list.first().id
                }
                DataUiState.Success(list)
            }
            .catch { error ->
                emit(unwrapStreamError(error, "Failed to load conversations"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    val messagesState: StateFlow<DataUiState<List<ChatMessage>>> =
        _selectedConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf<DataUiState<List<ChatMessage>>>(DataUiState.Success(emptyList()))
            } else {
                firestoreRepository.observeMessages(convId)
                    .map<List<ChatMessage>, DataUiState<List<ChatMessage>>> { DataUiState.Success(it) }
                    .catch { error -> emit(unwrapStreamError(error, "Failed to load messages")) }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Success(emptyList()))

    val agentTasksState: StateFlow<DataUiState<List<AgentTask>>> =
        firestoreRepository.observeAgentTasks()
            .map<List<AgentTask>, DataUiState<List<AgentTask>>> { DataUiState.Success(it) }
            .catch { error -> emit(unwrapStreamError(error, "Failed to load agent tasks")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DataUiState.Loading)

    val preferencesState: StateFlow<UserPreferences> =
        firestoreRepository.observePreferences()
            .map { it ?: UserPreferences(userId = userId) }
            .catch { error ->
                unwrapStreamError(error, "Failed to load preferences")
                emit(UserPreferences(userId = userId))
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000L),
                UserPreferences(userId = userId)
            )

    val localSecrets: StateFlow<LocalProviderSecrets> =
        localStore.secretsFlow.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            LocalProviderSecrets()
        )

    private val _streamingState = MutableStateFlow<StreamingMessageState?>(null)
    val streamingState: StateFlow<StreamingMessageState?> = _streamingState.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private val _isPlanningTask = MutableStateFlow(false)
    val isPlanningTask: StateFlow<Boolean> = _isPlanningTask.asStateFlow()

    private val _executingTaskId = MutableStateFlow<String?>(null)
    val executingTaskId: StateFlow<String?> = _executingTaskId.asStateFlow()

    private val _pendingAttachment = MutableStateFlow<PendingAttachment?>(null)
    val pendingAttachment: StateFlow<PendingAttachment?> = _pendingAttachment.asStateFlow()

    private val _connectionTest = MutableStateFlow<ProviderTestResult?>(null)
    val connectionTest: StateFlow<ProviderTestResult?> = _connectionTest.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _bannerIsError = MutableStateFlow(false)
    val bannerIsError: StateFlow<Boolean> = _bannerIsError.asStateFlow()

    private var activeGenerationJob: Job? = null

    private fun unwrapStreamError(error: Throwable, fallback: String): DataUiState.Error {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.e(TAG, fallback, root)
        return DataUiState.Error(root.localizedMessage ?: fallback)
    }

    private fun showNotice(message: String, isError: Boolean = false) {
        _bannerMessage.value = message
        _bannerIsError.value = isError
    }

    fun dismissNotice() {
        _bannerMessage.value = null
    }

    fun selectConversation(conversationId: String) {
        _selectedConversationId.value = conversationId
    }

    fun startNewChat() {
        _selectedConversationId.value = null
        _pendingAttachment.value = null
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _streamingState.value = null
        _isSending.value = false
    }

    fun clearAttachment() {
        _pendingAttachment.value = null
    }

    fun attachUri(context: Context, uri: Uri, forceImage: Boolean) {
        viewModelScope.launch {
            try {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri).orEmpty()
                val label = queryDisplayName(context, uri) ?: if (forceImage) "Image attachment" else "Document"
                val isImage = forceImage || mime.startsWith("image/")

                if (isImage) {
                    _pendingAttachment.value = PendingAttachment(
                        uriString = uri.toString(),
                        label = label,
                        mimeType = mime.ifBlank { "image/*" },
                        isImage = true
                    )
                    showNotice("Attached image: $label (analyzed directly by Gemini multimodal).")
                } else {
                    val isTextReadable = mime.startsWith("text/") ||
                        mime.contains("json") ||
                        mime.contains("xml") ||
                        mime.contains("csv") ||
                        label.endsWith(".txt", true) ||
                        label.endsWith(".md", true) ||
                        label.endsWith(".json", true) ||
                        label.endsWith(".kt", true) ||
                        label.endsWith(".py", true) ||
                        label.endsWith(".js", true) ||
                        label.endsWith(".csv", true)

                    if (!isTextReadable) {
                        showNotice(
                            "Direct extraction supports text, Markdown, JSON, CSV, and code files. Binary PDF/Office parsing requires a backend processor.",
                            isError = true
                        )
                        return@launch
                    }

                    val text = withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                            val chars = CharArray(24_000)
                            val count = reader.read(chars)
                            if (count > 0) String(chars, 0, count) else ""
                        }.orEmpty()
                    }
                    if (text.isBlank()) {
                        showNotice("Selected document appears empty.", isError = true)
                        return@launch
                    }
                    _pendingAttachment.value = PendingAttachment(
                        uriString = uri.toString(),
                        label = label,
                        mimeType = mime.ifBlank { "text/plain" },
                        isImage = false,
                        extractedText = text
                    )
                    showNotice("Attached document: $label (${text.length} chars loaded safely).")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Attachment failed", e)
                showNotice(e.localizedMessage ?: "Unable to read selected file.", isError = true)
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun sendMessage(context: Context, rawText: String) {
        val text = rawText.trim()
        val attachment = _pendingAttachment.value
        if (text.isEmpty() && attachment == null) return
        if (_isSending.value) return

        val prefs = preferencesState.value
        val provider = AiProvider.fromRaw(prefs.selectedProvider)
        val modelId = resolveActiveModelId(provider, prefs, localSecrets.value)
        val language = AppLanguage.fromCode(prefs.languageCode)

        val currentMessages = (messagesState.value as? DataUiState.Success)?.data.orEmpty()
        val displayPrompt = when {
            text.isNotEmpty() -> text
            attachment?.isImage == true -> "Analyze this attached image."
            else -> "Summarize and analyze this attached document."
        }

        val combinedPrompt = buildString {
            append(displayPrompt)
            if (attachment != null && !attachment.isImage && !attachment.extractedText.isNullOrBlank()) {
                append("\n\n--- Attached File: ${attachment.label} ---\n")
                append(attachment.extractedText)
            }
        }

        val systemInstruction = buildString {
            append(prefs.systemPersona.ifBlank { DEFAULT_SYSTEM_PERSONA })
            append(" Default reply language preference: ${language.englishName} (adapt automatically if the user writes in another language).")
        }

        activeGenerationJob = viewModelScope.launch {
            _isSending.value = true
            _pendingAttachment.value = null
            var convId = _selectedConversationId.value

            try {
                if (convId.isNullOrBlank()) {
                    val title = displayPrompt.take(48).replace("\n", " ")
                    val created = firestoreRepository.createConversation(
                        title = title,
                        provider = provider,
                        modelId = modelId,
                        systemPrompt = prefs.systemPersona.ifBlank { DEFAULT_SYSTEM_PERSONA }
                    )
                    convId = created.getOrThrow()
                    _selectedConversationId.value = convId
                }

                firestoreRepository.addMessage(
                    conversationId = convId,
                    role = MessageRole.USER,
                    content = displayPrompt,
                    modelUsed = modelId,
                    providerUsed = provider,
                    hasAttachment = attachment != null,
                    attachmentLabel = attachment?.label
                ).getOrThrow()

                val bitmap = if (provider == AiProvider.GEMINI && attachment?.isImage == true) {
                    geminiRepo.decodeScaledBitmap(context, Uri.parse(attachment.uriString))
                } else {
                    if (provider != AiProvider.GEMINI && attachment?.isImage == true) {
                        showNotice(
                            "Image analysis runs directly on built-in Gemini. Text prompt sent without image to ${provider.shortName}.",
                            isError = false
                        )
                    }
                    null
                }

                _streamingState.value = StreamingMessageState(
                    conversationId = convId,
                    content = "",
                    modelUsed = modelId,
                    providerUsed = provider
                )

                val (finalReply, actualModel) = if (provider == AiProvider.GEMINI) {
                    geminiRepo.streamChatTurn(
                        requestedModelId = modelId,
                        systemInstruction = systemInstruction,
                        history = currentMessages,
                        userPrompt = combinedPrompt,
                        attachedBitmap = bitmap
                    ) { accumulated, used ->
                        _streamingState.value = StreamingMessageState(
                            conversationId = convId,
                            content = accumulated,
                            modelUsed = used,
                            providerUsed = provider
                        )
                    }
                } else {
                    val buffer = StringBuilder()
                    thirdPartyClient.streamChat(
                        provider = provider,
                        modelId = modelId,
                        systemPrompt = systemInstruction,
                        history = currentMessages,
                        userPrompt = combinedPrompt,
                        secrets = localSecrets.value
                    ).collect { delta ->
                        buffer.append(delta)
                        _streamingState.value = StreamingMessageState(
                            conversationId = convId,
                            content = buffer.toString(),
                            modelUsed = modelId,
                            providerUsed = provider
                        )
                    }
                    val assembled = buffer.toString()
                    if (assembled.isBlank()) {
                        throw IllegalStateException("${provider.displayName} returned an empty response.")
                    }
                    assembled to modelId
                }

                firestoreRepository.addMessage(
                    conversationId = convId,
                    role = MessageRole.MODEL,
                    content = finalReply,
                    modelUsed = actualModel,
                    providerUsed = provider
                ).getOrThrow()

                val nextCount = (currentMessages.size + 2).toLong()
                firestoreRepository.updateConversationMeta(
                    conversationId = convId,
                    provider = provider,
                    modelId = modelId,
                    messageCount = nextCount,
                    lastMessagePreview = finalReply.replace("\n", " ").take(140)
                )

                if (prefs.ttsEnabled) {
                    voiceManager.speakText(
                        finalReply,
                        language,
                        localSecrets.value.speechRatePreset
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat turn failed", e)
                showNotice(e.localizedMessage ?: "Failed to generate response.", isError = true)
            } finally {
                _streamingState.value = null
                _isSending.value = false
            }
        }
    }

    fun editMessage(message: ChatMessage, newContent: String) {
        val convId = _selectedConversationId.value ?: return
        val trimmed = newContent.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            firestoreRepository.updateMessage(
                conversationId = convId,
                messageId = message.id,
                content = trimmed,
                markEdited = true
            ).onFailure { err ->
                showNotice(err.localizedMessage ?: "Could not update message.", isError = true)
            }
        }
    }

    fun deleteMessage(message: ChatMessage) {
        val convId = _selectedConversationId.value ?: return
        viewModelScope.launch {
            firestoreRepository.deleteMessage(convId, message.id)
                .onFailure { err ->
                    showNotice(err.localizedMessage ?: "Could not delete message.", isError = true)
                }
        }
    }

    fun regenerateReply(context: Context, targetModelMessage: ChatMessage) {
        val convId = _selectedConversationId.value ?: return
        val messages = (messagesState.value as? DataUiState.Success)?.data.orEmpty()
        val idx = messages.indexOfFirst { it.id == targetModelMessage.id }
        if (idx <= 0) return
        val precedingUser = messages.subList(0, idx).lastOrNull {
            MessageRole.fromRaw(it.role) == MessageRole.USER
        } ?: return

        viewModelScope.launch {
            firestoreRepository.deleteMessage(convId, targetModelMessage.id)
            sendMessage(context, precedingUser.content)
        }
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            firestoreRepository.deleteConversation(conversationId).onSuccess {
                if (_selectedConversationId.value == conversationId) {
                    _selectedConversationId.value = null
                }
                showNotice("Conversation deleted.")
            }.onFailure { err ->
                showNotice(err.localizedMessage ?: "Failed to delete conversation.", isError = true)
            }
        }
    }

    fun updateSystemPersona(newPersona: String) {
        val trimmed = newPersona.trim().ifBlank { DEFAULT_SYSTEM_PERSONA }
        updatePreferences { it.copy(systemPersona = trimmed) }
        _selectedConversationId.value?.let { convId ->
            viewModelScope.launch {
                firestoreRepository.updateConversationMeta(convId, systemPrompt = trimmed)
            }
        }
        showNotice("System persona updated.")
    }

    // --- AGENT TASK AUTOMATION ---

    fun planAgentTask(goal: String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || _isPlanningTask.value) return
        val language = AppLanguage.fromCode(preferencesState.value.languageCode)
        val langNote = "Respond in ${language.englishName}."

        viewModelScope.launch {
            _isPlanningTask.value = true
            try {
                val plan = geminiRepo.planAgentTask(trimmed, langNote)
                firestoreRepository.createAgentTask(
                    goal = trimmed,
                    summary = plan.summary,
                    steps = plan.steps,
                    requiresConfirmation = plan.requiresConfirmation
                ).onSuccess {
                    showNotice(
                        if (plan.requiresConfirmation) {
                            "Plan created. Review consequential steps and confirm before execution."
                        } else {
                            "Plan created with ${plan.steps.size} safe steps."
                        }
                    )
                }.onFailure { err ->
                    showNotice(err.localizedMessage ?: "Could not save task plan.", isError = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent planning failed", e)
                showNotice(e.localizedMessage ?: "Failed to break down task.", isError = true)
            } finally {
                _isPlanningTask.value = false
            }
        }
    }

    fun confirmAndExecuteTask(task: AgentTask) {
        if (_executingTaskId.value != null) return
        val language = AppLanguage.fromCode(preferencesState.value.languageCode)
        val langNote = "Respond in ${language.englishName}."

        viewModelScope.launch {
            _executingTaskId.value = task.id
            val workingSteps = task.steps.toMutableList()
            val accumulatedResults = StringBuilder()
            try {
                firestoreRepository.updateAgentTask(
                    taskId = task.id,
                    summary = task.summary,
                    status = AgentTaskStatus.RUNNING,
                    steps = workingSteps,
                    confirmed = true
                )

                for (i in workingSteps.indices) {
                    val step = workingSteps[i]
                    workingSteps[i] = step.copy(status = "RUNNING")
                    firestoreRepository.updateAgentTask(
                        taskId = task.id,
                        summary = "Running step ${i + 1} of ${workingSteps.size}: ${step.title}",
                        status = AgentTaskStatus.RUNNING,
                        steps = workingSteps,
                        confirmed = true
                    )

                    val stepResult = geminiRepo.executeAgentStep(
                        goal = task.goal,
                        step = step,
                        priorResults = accumulatedResults.toString(),
                        languageInstruction = langNote
                    )
                    workingSteps[i] = step.copy(status = "DONE", result = stepResult.take(1000))
                    accumulatedResults.append("${step.title}: ${stepResult.take(280)}\n")
                }

                firestoreRepository.updateAgentTask(
                    taskId = task.id,
                    summary = "Completed ${workingSteps.size} safe steps. Ready for your review.",
                    status = AgentTaskStatus.COMPLETED,
                    steps = workingSteps,
                    confirmed = true
                )
                showNotice("Agent task completed.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent execution failed", e)
                firestoreRepository.updateAgentTask(
                    taskId = task.id,
                    summary = "Stopped: ${e.localizedMessage ?: "Execution failed"}",
                    status = AgentTaskStatus.FAILED,
                    steps = workingSteps,
                    confirmed = true
                )
                showNotice(e.localizedMessage ?: "Agent execution failed.", isError = true)
            } finally {
                _executingTaskId.value = null
            }
        }
    }

    fun cancelAgentTask(task: AgentTask) {
        viewModelScope.launch {
            firestoreRepository.updateAgentTask(
                taskId = task.id,
                summary = "Cancelled by user.",
                status = AgentTaskStatus.CANCELLED,
                steps = task.steps,
                confirmed = false
            ).onSuccess {
                showNotice("Task cancelled.")
            }
        }
    }

    fun deleteAgentTask(taskId: String) {
        viewModelScope.launch {
            firestoreRepository.deleteAgentTask(taskId)
        }
    }

    // --- SETTINGS & PROVIDER CONFIG ---

    fun selectProvider(provider: AiProvider) {
        val defaultModel = if (provider == AiProvider.CUSTOM) {
            localSecrets.value.customModelId.ifBlank { "custom-model" }
        } else {
            ModelCatalog.defaultModelFor(provider).modelId
        }
        updatePreferences { it.copy(selectedProvider = provider.name, selectedModelId = defaultModel) }
        _connectionTest.value = null
    }

    fun selectModel(modelId: String) {
        updatePreferences { it.copy(selectedModelId = modelId) }
        _connectionTest.value = null
    }

    fun selectLanguage(language: AppLanguage) {
        updatePreferences { it.copy(languageCode = language.code) }
    }

    fun selectAccentTheme(theme: AccentTheme) {
        updatePreferences { it.copy(accentTheme = theme.name) }
    }

    fun setTtsEnabled(enabled: Boolean) {
        updatePreferences { it.copy(ttsEnabled = enabled) }
        if (!enabled) voiceManager.stopSpeaking()
    }

    fun setHistorySyncEnabled(enabled: Boolean) {
        updatePreferences { it.copy(historySyncEnabled = enabled) }
    }

    fun saveApiKey(provider: AiProvider, key: String) {
        viewModelScope.launch {
            localStore.saveProviderKey(provider, key)
            showNotice("${provider.displayName} API key saved locally on device only.")
        }
    }

    fun saveCustomEndpoint(baseUrl: String, modelId: String) {
        viewModelScope.launch {
            localStore.saveCustomEndpoint(baseUrl, modelId)
            updatePreferences {
                it.copy(
                    selectedProvider = AiProvider.CUSTOM.name,
                    selectedModelId = modelId.trim().ifBlank { "custom-model" }
                )
            }
            showNotice("Custom endpoint saved locally.")
        }
    }

    fun saveSpeechRate(preset: String) {
        viewModelScope.launch {
            localStore.saveSpeechRate(preset)
        }
    }

    fun testActiveConnection() {
        val prefs = preferencesState.value
        val provider = AiProvider.fromRaw(prefs.selectedProvider)
        val modelId = resolveActiveModelId(provider, prefs, localSecrets.value)
        viewModelScope.launch {
            _isTestingConnection.value = true
            _connectionTest.value = null
            try {
                val result = if (provider == AiProvider.GEMINI) {
                    geminiRepo.checkHealth()
                } else {
                    thirdPartyClient.testConnection(provider, modelId, localSecrets.value)
                }
                _connectionTest.value = result
            } finally {
                _isTestingConnection.value = false
            }
        }
    }

    private fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        val next = transform(preferencesState.value)
        viewModelScope.launch {
            firestoreRepository.savePreferences(next).onFailure { err ->
                showNotice(err.localizedMessage ?: "Failed to save preferences.", isError = true)
            }
        }
    }

    // --- EXPORT / IMPORT / CLEAR ---

    fun exportConversationsToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val conversations = (conversationsState.value as? DataUiState.Success)?.data.orEmpty()
                val json = JSONObject().apply {
                    put("app", "NUMAN ai")
                    put("exportedAt", System.currentTimeMillis())
                    put("conversationCount", conversations.size)
                    val arr = JSONArray()
                    conversations.forEach { conv ->
                        arr.put(
                            JSONObject().apply {
                                put("title", conv.title)
                                put("provider", conv.provider)
                                put("modelId", conv.modelId)
                                put("systemPrompt", conv.systemPrompt)
                                put("lastMessagePreview", conv.lastMessagePreview)
                            }
                        )
                    }
                    put("conversations", arr)
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toString(2).toByteArray(Charsets.UTF_8))
                    }
                }
                showNotice("Exported ${conversations.size} conversation summaries to JSON.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice(e.localizedMessage ?: "Export failed.", isError = true)
            }
        }
    }

    fun importConversationsFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val root = JSONObject(raw)
                val arr = root.optJSONArray("conversations") ?: JSONArray()
                var imported = 0
                for (i in 0 until arr.length().coerceAtMost(20)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "Imported Chat")
                    val provider = AiProvider.fromRaw(obj.optString("provider"))
                    val modelId = obj.optString("modelId", "gemini-4-hydrogen")
                    val persona = obj.optString("systemPrompt", DEFAULT_SYSTEM_PERSONA)
                    val preview = obj.optString("lastMessagePreview", "")
                    val res = firestoreRepository.createConversation(title, provider, modelId, persona)
                    val id = res.getOrNull()
                    if (id != null && preview.isNotBlank()) {
                        firestoreRepository.addMessage(
                            conversationId = id,
                            role = MessageRole.MODEL,
                            content = preview,
                            modelUsed = modelId,
                            providerUsed = provider
                        )
                        imported++
                    } else if (id != null) {
                        imported++
                    }
                }
                showNotice("Imported $imported conversation(s).")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showNotice("Invalid import file: ${e.localizedMessage ?: "parse error"}", isError = true)
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            firestoreRepository.clearAllUserData()
                .onSuccess {
                    localStore.clearAllSecrets()
                    voiceManager.clearTranscript()
                    _selectedConversationId.value = null
                    showNotice("Cleared all conversations, tasks, and local API keys.")
                }
                .onFailure { err ->
                    showNotice(err.localizedMessage ?: "Failed to clear data.", isError = true)
                }
        }
    }

    private fun resolveActiveModelId(
        provider: AiProvider,
        prefs: UserPreferences,
        secrets: LocalProviderSecrets
    ): String = when {
        provider == AiProvider.CUSTOM -> secrets.customModelId.ifBlank { "custom-model" }
        prefs.selectedModelId.isNotBlank() -> prefs.selectedModelId
        else -> ModelCatalog.defaultModelFor(provider).modelId
    }

    override fun onCleared() {
        super.onCleared()
        activeGenerationJob?.cancel()
        voiceManager.release()
    }
}
