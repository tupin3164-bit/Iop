package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.AiProvider
import com.example.data.AppLanguage
import com.example.data.ChatMessage
import com.example.data.Conversation
import com.example.data.MessageRole
import com.example.data.ModelCatalog
import com.example.ui.AppViewModel
import com.example.ui.DataUiState
import com.example.ui.components.GlassCard
import com.example.ui.components.MarkdownMessageBody
import com.example.ui.components.ModelBadgePill
import com.example.ui.theme.LocalGlassTokens
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: AppViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tokens = LocalGlassTokens.current

    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val selectedConvId by viewModel.selectedConversationId.collectAsStateWithLifecycle()
    val streamingState by viewModel.streamingState.collectAsStateWithLifecycle()
    val isSending by viewModel.isSending.collectAsStateWithLifecycle()
    val prefs by viewModel.preferencesState.collectAsStateWithLifecycle()
    val localSecrets by viewModel.localSecrets.collectAsStateWithLifecycle()
    val pendingAttachment by viewModel.pendingAttachment.collectAsStateWithLifecycle()

    val provider = AiProvider.fromRaw(prefs.selectedProvider)
    val language = AppLanguage.fromCode(prefs.languageCode)
    val activeModel = ModelCatalog.find(
        provider,
        if (provider == AiProvider.CUSTOM) localSecrets.customModelId else prefs.selectedModelId
    )
    val hasValidAuth = !provider.requiresApiKey || localSecrets.keyFor(provider).isNotBlank()

    var inputText by remember { mutableStateOf("") }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showPersonaDialog by remember { mutableStateOf(false) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }

    val listState = rememberLazyListState()
    val messages = (messagesState as? DataUiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, streamingState?.content?.length) {
        val total = messages.size + (if (streamingState != null) 1 else 0)
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.attachUri(context, uri, forceImage = true)
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.attachUri(context, uri, forceImage = false)
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val spoken = matches?.firstOrNull().orEmpty()
        if (spoken.isNotBlank()) {
            inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
        }
    }

    val launchSpeech = {
        val localeTag = when (language) {
            AppLanguage.ENGLISH -> Locale.US.toLanguageTag()
            AppLanguage.URDU -> "ur-PK"
            AppLanguage.ARABIC -> "ar-SA"
            AppLanguage.HINDI -> "hi-IN"
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your prompt...")
        }
        runCatching { speechLauncher.launch(intent) }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchSpeech()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { showHistorySheet = true },
                modifier = Modifier.testTag("chat_history_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Conversation history",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            ModelBadgePill(
                provider = provider,
                modelLabel = activeModel.displayName,
                isConnected = hasValidAuth,
                onClick = { showModelSheet = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("model_selector_pill")
            )

            IconButton(
                onClick = { showPersonaDialog = true },
                modifier = Modifier.testTag("persona_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = "System persona",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = { viewModel.startNewChat() },
                modifier = Modifier.testTag("new_chat_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = "New chat",
                    tint = tokens.glowPrimary
                )
            }
        }

        // Message Stream
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                messagesState is DataUiState.Loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = tokens.glowPrimary
                    )
                }
                messagesState is DataUiState.Error -> {
                    val err = (messagesState as DataUiState.Error).message
                    GlassCard(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(20.dp)
                    ) {
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                messages.isEmpty() && streamingState == null -> {
                    EmptyChatWelcome(
                        language = language,
                        onPromptSelected = { prompt ->
                            inputText = prompt
                            viewModel.sendMessage(context, prompt)
                            inputText = ""
                        }
                    )
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 820.dp)
                            .align(Alignment.Center),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            MessageBubble(
                                message = msg,
                                onCopy = { clipboard.setText(AnnotatedString(msg.content)) },
                                onSpeak = {
                                    viewModel.voiceManager.speakText(
                                        msg.content,
                                        language,
                                        localSecrets.speechRatePreset
                                    )
                                },
                                onEdit = { editingMessage = msg },
                                onRegenerate = { viewModel.regenerateReply(context, msg) },
                                onDelete = { viewModel.deleteMessage(msg) }
                            )
                        }

                        streamingState?.let { stream ->
                            if (stream.conversationId == selectedConvId) {
                                item(key = "streaming_active") {
                                    StreamingBubble(
                                        text = stream.content,
                                        modelLabel = stream.modelUsed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Attachment chip preview
        AnimatedVisibility(visible = pendingAttachment != null) {
            pendingAttachment?.let { att ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.glowPrimary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, tokens.glowPrimary.copy(alpha = 0.4f)),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (att.isImage) Icons.Rounded.Image else Icons.Rounded.AttachFile,
                            contentDescription = null,
                            tint = tokens.glowPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = att.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        IconButton(onClick = { viewModel.clearAttachment() }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Remove attachment",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Composer Bar
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            contentPadding = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 820.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = when (language) {
                                AppLanguage.URDU -> "اردو یا انگریزی میں کچھ بھی پوچھیں..."
                                AppLanguage.ARABIC -> "اسأل أي شيء بالعربية أو الإنجليزية..."
                                AppLanguage.HINDI -> "हिन्दी या अंग्रेजी में कुछ भी पूछें..."
                                AppLanguage.ENGLISH -> "Ask anything in English, Urdu, Arabic, or Hindi..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_prompt_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("attach_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = "Attach image via Photo Picker",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                docPicker.launch(arrayOf("text/*", "application/json", "application/xml"))
                            },
                            modifier = Modifier.testTag("attach_document_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = "Attach text document",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) launchSpeech()
                                else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.testTag("chat_mic_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Voice input",
                                tint = tokens.glowPrimary
                            )
                        }
                    }

                    if (isSending) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { viewModel.stopGeneration() }
                                .testTag("stop_generation_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = "Stop streaming",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    } else {
                        val canSend = inputText.isNotBlank() || pendingAttachment != null
                        Surface(
                            shape = CircleShape,
                            color = if (canSend) tokens.glowPrimary else MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(enabled = canSend) {
                                    val outgoing = inputText
                                    inputText = ""
                                    viewModel.sendMessage(context, outgoing)
                                }
                                .testTag("send_message_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send message",
                                    tint = if (canSend) Color(0xFF04101D) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // History Sheet
    if (showHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            HistorySheetContent(
                conversationsState = conversationsState,
                selectedId = selectedConvId,
                onNewChat = {
                    viewModel.startNewChat()
                    showHistorySheet = false
                },
                onSelect = { conv ->
                    viewModel.selectConversation(conv.id)
                    showHistorySheet = false
                },
                onDelete = { conv -> viewModel.deleteConversation(conv.id) }
            )
        }
    }

    // Model Selector Sheet
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            ModelPickerSheetContent(
                currentProvider = provider,
                currentModelId = prefs.selectedModelId,
                hasKey = { p -> !p.requiresApiKey || localSecrets.keyFor(p).isNotBlank() },
                onSelectProvider = { viewModel.selectProvider(it) },
                onSelectModel = {
                    viewModel.selectModel(it)
                    showModelSheet = false
                },
                onConfigureKeys = {
                    showModelSheet = false
                    onOpenSettings()
                }
            )
        }
    }

    // System Persona Dialog
    if (showPersonaDialog) {
        var draftPersona by remember(prefs.systemPersona) { mutableStateOf(prefs.systemPersona) }
        AlertDialog(
            onDismissRequest = { showPersonaDialog = false },
            title = { Text("System Persona") },
            text = {
                OutlinedTextField(
                    value = draftPersona,
                    onValueChange = { draftPersona = it },
                    label = { Text("Assistant instruction") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSystemPersona(draftPersona)
                        showPersonaDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showPersonaDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Edit Message Dialog
    editingMessage?.let { target ->
        var editedText by remember(target.id) { mutableStateOf(target.content) }
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("Edit message") },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    minLines = 2,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.editMessage(target, editedText)
                        editingMessage = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EmptyChatWelcome(
    language: AppLanguage,
    onPromptSelected: (String) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_agent_hero) else null
    val starters = remember(language) {
        when (language) {
            AppLanguage.URDU -> listOf(
                "مصنوعی ذہانت کیسے کام کرتی ہے؟ آسان اردو میں سمجھائیں",
                "موبائل ایپ لانچ کرنے کا 5 نکاتی منصوبہ بنائیں",
                "Kotlin Coroutines اور Flow کی مختصر مثال لکھیں"
            )
            AppLanguage.ARABIC -> listOf(
                "اشرح لي كيف تعمل نماذج الذكاء الاصطناعي ببساطة",
                "اكتب خطة عملية من ٥ خطوات لتعلم برمجة أندرويد",
                "أنشئ مثالًا سريعًا بلغة Kotlin باستخدام Flow"
            )
            AppLanguage.HINDI -> listOf(
                "सरल हिन्दी में बताएं कि AI एजेंट कैसे काम करता है",
                "प्रोडक्टिविटी बढ़ाने के 5 व्यावहारिक सुझाव दें",
                "Kotlin में Coroutines का एक छोटा उदाहरण लिखें"
            )
            AppLanguage.ENGLISH -> listOf(
                "Explain quantum computing in 3 crisp analogies",
                "Write a Kotlin Flow retry helper with exponential backoff",
                "Help me draft a bilingual Urdu & English welcome message"
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 7.5f)
                .clip(RoundedCornerShape(24.dp))
        ) {
            AsyncImage(
                model = R.drawable.img_agent_hero,
                contentDescription = "NUMAN ai welcome banner",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC060912)))
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            ) {
                Text(
                    text = "Ready when you are",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Ask, attach an image or text doc, or speak in any language.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            starters.forEach { prompt ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, tokens.cardBorder.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onPromptSelected(prompt) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = tokens.glowPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit,
    onDelete: () -> Unit
) {
    val isUser = MessageRole.fromRaw(message.role) == MessageRole.USER
    val tokens = LocalGlassTokens.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            color = if (isUser) {
                tokens.glowPrimary.copy(alpha = 0.16f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f)
            },
            border = BorderStroke(
                1.dp,
                if (isUser) tokens.glowPrimary.copy(alpha = 0.4f) else tokens.cardBorder.copy(alpha = 0.55f)
            ),
            modifier = Modifier.widthIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isUser) "You" else message.modelUsed.ifBlank { "NUMAN ai" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) tokens.glowPrimary else tokens.glowSecondary
                    )
                    if (message.edited) {
                        Text(
                            text = "· edited",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (message.hasAttachment && message.attachmentLabel.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.06f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AttachFile,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = tokens.glowPrimary
                            )
                            Text(
                                text = message.attachmentLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (isUser) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    MarkdownMessageBody(text = message.content)
                }
            }
        }

        // Action bar (48.dp touch targets on every IconButton)
        Row(
            modifier = Modifier.padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy message",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isUser) {
                IconButton(onClick = onSpeak) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = "Read aloud",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRegenerate) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Regenerate reply",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit message",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete message",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StreamingBubble(
    text: String,
    modelLabel: String
) {
    val tokens = LocalGlassTokens.current
    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, tokens.glowPrimary.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(max = 640.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = tokens.glowPrimary
                )
                Text(
                    text = "$modelLabel · streaming",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.glowPrimary
                )
            }
            if (text.isBlank()) {
                Text(
                    text = "Thinking...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                MarkdownMessageBody(text = text)
            }
        }
    }
}

@Composable
private fun HistorySheetContent(
    conversationsState: DataUiState<List<Conversation>>,
    selectedId: String?,
    onNewChat: () -> Unit,
    onSelect: (Conversation) -> Unit,
    onDelete: (Conversation) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Conversations",
                style = MaterialTheme.typography.titleLarge
            )
            TextButton(onClick = onNewChat) {
                Icon(Icons.Rounded.AddComment, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Chat")
            }
        }

        when (conversationsState) {
            DataUiState.Loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            is DataUiState.Error -> Text(conversationsState.message, color = MaterialTheme.colorScheme.error)
            is DataUiState.Success -> {
                if (conversationsState.data.isEmpty()) {
                    Text(
                        text = "No saved conversations yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(conversationsState.data, key = { it.id }) { conv ->
                            val isSelected = conv.id == selectedId
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSelect(conv) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = conv.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = conv.lastMessagePreview.ifBlank { conv.modelId },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onDelete(conv) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete conversation",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ModelPickerSheetContent(
    currentProvider: AiProvider,
    currentModelId: String,
    hasKey: (AiProvider) -> Boolean,
    onSelectProvider: (AiProvider) -> Unit,
    onSelectModel: (String) -> Unit,
    onConfigureKeys: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(text = "Select Provider & Model", style = MaterialTheme.typography.titleLarge)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiProvider.entries.forEach { provider ->
                FilterChip(
                    selected = provider == currentProvider,
                    onClick = { onSelectProvider(provider) },
                    label = { Text(provider.shortName) }
                )
            }
        }

        if (currentProvider.requiresApiKey && !hasKey(currentProvider)) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${currentProvider.displayName} needs an API key in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onConfigureKeys) {
                        Text("Settings")
                    }
                }
            }
        }

        val models = ModelCatalog.modelsFor(currentProvider)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            models.forEach { model ->
                val selected = model.modelId == currentModelId
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectModel(model.modelId) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = model.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = model.modelId,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = model.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}
