package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ai.LiveVoiceState
import com.example.data.AppLanguage
import com.example.ui.AppViewModel
import com.example.ui.components.GlassCard
import com.example.ui.components.WaveformBars
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.StatusEmerald

@Composable
fun VoiceScreen(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalGlassTokens.current
    val voiceManager = viewModel.voiceManager

    val liveState by voiceManager.state.collectAsStateWithLifecycle()
    val transcript by voiceManager.transcript.collectAsStateWithLifecycle()
    val micMuted by voiceManager.micMuted.collectAsStateWithLifecycle()
    val audioLevel by voiceManager.audioLevel.collectAsStateWithLifecycle()
    val isTtsSpeaking by voiceManager.isTtsSpeaking.collectAsStateWithLifecycle()
    val prefs by viewModel.preferencesState.collectAsStateWithLifecycle()
    val language = AppLanguage.fromCode(prefs.languageCode)

    val voices = remember { listOf("Aoede", "Puck", "Charon", "Kore") }
    var selectedVoice by remember { mutableStateOf("Aoede") }
    var permissionDenied by remember { mutableStateOf(false) }

    val startLive = {
        permissionDenied = false
        voiceManager.startLiveSession(
            scope = scope,
            language = language,
            systemPersona = prefs.systemPersona,
            voiceName = selectedVoice
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startLive()
        else permissionDenied = true
    }

    val dictationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            voiceManager.appendTranscript(fromUser = true, text = spoken)
            viewModel.sendMessage(context, spoken)
        }
    }

    val isActive = liveState is LiveVoiceState.Connecting ||
        liveState is LiveVoiceState.Listening ||
        liveState is LiveVoiceState.Speaking

    val pulseTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseVal"
    )

    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_voice_orb) else null

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Gemini Live Voice",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Model: gemini-4-live · ${language.nativeLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.glowPrimary
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isActive) StatusEmerald.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (isActive) StatusEmerald.copy(alpha = 0.45f) else tokens.cardBorder
                )
            ) {
                Text(
                    text = when (liveState) {
                        LiveVoiceState.Idle -> "STANDBY"
                        LiveVoiceState.Connecting -> "CONNECTING"
                        LiveVoiceState.Listening -> "LISTENING"
                        LiveVoiceState.Speaking -> "SPEAKING"
                        is LiveVoiceState.Error -> "ERROR"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Animated Live Orb
        Box(
            modifier = Modifier.size(210.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = size.minDimension * 0.36f
                if (isActive) {
                    val r1 = baseRadius + pulse * size.minDimension * 0.14f
                    drawCircle(
                        color = tokens.glowPrimary.copy(alpha = (1f - pulse) * 0.55f),
                        radius = r1,
                        style = Stroke(width = 3f)
                    )
                    val r2 = baseRadius + audioLevel * size.minDimension * 0.11f
                    drawCircle(
                        color = tokens.glowSecondary.copy(alpha = 0.35f),
                        radius = r2,
                        style = Stroke(width = 4f)
                    )
                } else {
                    drawCircle(
                        color = tokens.glowPrimary.copy(alpha = 0.2f),
                        radius = baseRadius + 10f,
                        style = Stroke(width = 2f)
                    )
                }
            }
            AsyncImage(
                model = R.drawable.img_voice_orb,
                contentDescription = "Gemini Live glowing holographic voice orb",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(152.dp)
                    .clip(CircleShape)
            )
        }

        WaveformBars(
            active = isActive || isTtsSpeaking,
            level = if (isActive) audioLevel else if (isTtsSpeaking) 0.55f else 0f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        // Voice Selection Chips
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            voices.forEach { voice ->
                FilterChip(
                    selected = selectedVoice == voice,
                    onClick = { selectedVoice = voice },
                    enabled = !isActive,
                    label = { Text(voice) }
                )
            }
        }

        // Error or Permission message
        if (permissionDenied) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Microphone permission is required for live voice conversations. Enable it in Android App Settings to continue.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                    textAlign = TextAlign.Center
                )
            }
        }

        if (liveState is LiveVoiceState.Error) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = (liveState as LiveVoiceState.Error).message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                    textAlign = TextAlign.Center
                )
            }
        }

        // Controls
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isActive) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, tokens.cardBorder),
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .clickable { voiceManager.toggleMute() }
                        .testTag("live_mute_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = if (micMuted) "Unmute microphone" else "Mute microphone",
                            tint = if (micMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Button(
                    onClick = { voiceManager.stopLiveSession(scope) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("live_stop_button")
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("End Live")
                }
            } else {
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) startLive()
                        else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.glowPrimary,
                        contentColor = Color(0xFF04101D)
                    ),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("live_start_button")
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start Live Voice")
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, tokens.cardBorder),
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (isTtsSpeaking) {
                                voiceManager.stopSpeaking()
                            } else {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(
                                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                    )
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate a prompt for chat")
                                }
                                runCatching { dictationLauncher.launch(intent) }
                            }
                        }
                        .testTag("voice_dictate_fallback_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isTtsSpeaking) Icons.Rounded.VolumeOff else Icons.Rounded.RecordVoiceOver,
                            contentDescription = if (isTtsSpeaking) "Stop speaking" else "Single-turn voice dictation",
                            tint = tokens.glowPrimary
                        )
                    }
                }
            }
        }

        // Live Transcript Panel
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = 12.dp
        ) {
            if (transcript.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Tap Start Live Voice for real-time two-way audio with Gemini Live, or tap the speech icon for quick dictation into Chat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(transcript, key = { it.id }) { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (entry.fromUser) {
                                    tokens.glowPrimary.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            ) {
                                Text(
                                    text = entry.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
